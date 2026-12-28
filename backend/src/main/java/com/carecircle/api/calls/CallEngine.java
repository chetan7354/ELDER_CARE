package com.carecircle.api.calls;

import com.carecircle.api.incidents.IncidentService;
import com.carecircle.api.medications.MedicationService;
import com.carecircle.api.dialogue.ScriptedDialogueEngine;
import java.util.LinkedHashMap;
import java.time.ZoneId;
import java.time.LocalDate;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.care.SeniorStatus;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.consent.ConsentPurpose;
import com.carecircle.api.consent.ConsentService;
import com.carecircle.api.dialogue.DialogueEngine;
import com.carecircle.api.dialogue.DialogueState;
import com.carecircle.api.dialogue.SafetyRules;
import com.carecircle.api.jobs.JobQueue;
import com.carecircle.api.telephony.TelephonyProvider;
import com.carecircle.api.telephony.TelephonyUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * The check-in state machine: start → place call → outcome → retry or finish.
 * Every step re-reads and locks state before acting, so duplicate jobs and duplicate provider events
 * are harmless. No step ever turns "unknown" into "success".
 */
@Service
public class CallEngine {
    private static final Logger log = LoggerFactory.getLogger(CallEngine.class);
    public static final String JOB_START = "START_CHECKIN";
    public static final String JOB_PLACE = "PLACE_CALL";
    public static final String JOB_TIMEOUT = "CALL_TIMEOUT";

    private final WellnessCheckinRepository checkins;
    private final CallAttemptRepository attempts;
    private final CallSessionRepository sessions;
    private final ElderlyProfileRepository seniors;
    private final ConsentService consent;
    private final TelephonyProvider telephony;
    private final DialogueEngine dialogue;
    private final MedicationService medications;
    private final IncidentService incidents;
    private final JobQueue jobs;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CallProperties props;
    private final Clock clock;

    public CallEngine(WellnessCheckinRepository checkins, CallAttemptRepository attempts, CallSessionRepository sessions,
                      ElderlyProfileRepository seniors, ConsentService consent, TelephonyProvider telephony,
                      DialogueEngine dialogue, JobQueue jobs, AuditService audit, JdbcClient jdbc, ObjectMapper json,
                      CallProperties props, Clock clock, MedicationService medications,
                      @org.springframework.context.annotation.Lazy IncidentService incidents) {
        this.incidents = incidents;
        this.medications = medications;
        this.checkins = checkins;
        this.attempts = attempts;
        this.sessions = sessions;
        this.seniors = seniors;
        this.consent = consent;
        this.telephony = telephony;
        this.dialogue = dialogue;
        this.jobs = jobs;
        this.audit = audit;
        this.jdbc = jdbc;
        this.json = json;
        this.props = props;
        this.clock = clock;
    }

    // ---------- 1. start ----------

    @Transactional
    public void startCheckin(UUID checkinId) {
        WellnessCheckin c = checkins.findForUpdate(checkinId).orElse(null);
        if (c == null || c.getState() != CheckinState.SCHEDULED) return; // duplicate or already handled
        Instant now = clock.instant();
        ElderlyProfile senior = seniors.findLive(c.getElderlyProfileId()).orElse(null);
        if (senior == null || senior.getStatus() == SeniorStatus.PAUSED || senior.getStatus() == SeniorStatus.INACTIVE) {
            c.moveTo(CheckinState.SKIPPED_PAUSED, now, "Calls are paused for this person");
            systemAudit("CHECKIN_SKIPPED", c, Map.of("reason", "PAUSED"));
            return;
        }
        if (!consent.isGranted(c.getElderlyProfileId(), ConsentPurpose.SCHEDULED_CALLS)) {
            c.moveTo(CheckinState.SKIPPED_NO_CONSENT, now, "No consent for scheduled calls");
            systemAudit("CHECKIN_SKIPPED", c, Map.of("reason", "NO_CONSENT"));
            return;
        }
        newAttempt(c, now);
    }

    private void newAttempt(WellnessCheckin c, Instant now) {
        int n = c.nextAttemptNumber();
        CallAttempt a = new CallAttempt(c.getId(), n, telephony.name());
        attempts.saveAndFlush(a);
        // A retry stays in RETRY_WAIT until it is actually dialled, so the family never sees
        // "Calling now" during the 10-20 minute gap between attempts.
        if (c.getState() == CheckinState.SCHEDULED) {
            c.moveTo(CheckinState.CALLING, now, null);
        }
        checkins.saveAndFlush(c);
        Instant at = c.getScheduledFor().plus(Duration.ofMinutes(props.attemptOffsetsMinutes().get(n - 1)));
        if (at.isBefore(now)) at = now;
        jobs.enqueue(JOB_PLACE, Map.of("attemptId", a.getId().toString()), at, "place:" + a.getId());
    }

    // ---------- 2. place the call ----------

    @Transactional
    public void placeCall(UUID attemptId) {
        CallAttempt a = attempts.findForUpdate(attemptId).orElse(null);
        if (a == null || a.getRequestedAt() != null || a.isFinished()) return;
        WellnessCheckin c = checkins.findForUpdate(a.getCheckinId()).orElseThrow();
        if (c.getState().isTerminal()) return;
        Instant now = clock.instant();
        // Re-check consent right before dialling: the senior may have withdrawn since the check-in started.
        if (!consent.isGranted(c.getElderlyProfileId(), ConsentPurpose.SCHEDULED_CALLS)) {
            a.finish(CallOutcome.UNKNOWN, "not placed: consent withdrawn", now);
            c.moveTo(CheckinState.SKIPPED_NO_CONSENT, now, "Consent withdrawn before the call");
            systemAudit("CHECKIN_SKIPPED", c, Map.of("reason", "CONSENT_WITHDRAWN"));
            return;
        }
        ElderlyProfile senior = seniors.findLive(c.getElderlyProfileId()).orElseThrow();
        try {
            String providerCallId = telephony.placeCall(a.getId(), senior.getPhoneE164());
            a.requested(providerCallId, now, now.plusSeconds(props.answerTimeoutSeconds()));
            attempts.saveAndFlush(a);
            if (c.getState() != CheckinState.CALLING) {
                c.moveTo(CheckinState.CALLING, now, null);
                checkins.saveAndFlush(c);
            }
            jobs.enqueue(JOB_TIMEOUT, Map.of("attemptId", a.getId().toString()), a.getExpectedBy(), "timeout:" + a.getId());
        } catch (TelephonyUnavailableException e) {
            log.warn("Telephony unavailable for attempt {}: {}", a.getId(), e.getMessage());
            a.finish(CallOutcome.PROVIDER_ERROR, e.getMessage(), now);
            attempts.saveAndFlush(a);
            afterFailedAttempt(c, a, now);
        }
    }

    // ---------- 3. provider events (webhook path) ----------

    public enum ProviderEvent { RINGING, ANSWERED, NO_ANSWER, BUSY, REJECTED, SWITCHED_OFF, NETWORK_FAILURE, INVALID_NUMBER, VOICEMAIL, COMPLETED }

    /**
     * Idempotent: the (provider, eventId) pair is recorded first; a duplicate returns false and changes nothing.
     */
    @Transactional
    public boolean recordProviderEvent(String provider, String eventId, String providerCallId, ProviderEvent event, String rawPayload) {
        int inserted = jdbc.sql("""
                insert into provider_webhook_events (id, provider, provider_event_id, event_type, payload, processed_at)
                values (:id, :provider, :eventId, :type, cast(:payload as jsonb), now())
                on conflict (provider, provider_event_id) do nothing
                """)
                .param("id", UUID.randomUUID()).param("provider", provider).param("eventId", eventId)
                .param("type", event.name()).param("payload", rawPayload == null ? "{}" : rawPayload)
                .update();
        if (inserted == 0) return false;

        CallAttempt a = attempts.findByProviderCall(provider, providerCallId)
                .flatMap(x -> attempts.findForUpdate(x.getId()))
                .orElseThrow(() -> ApiException.notFound("Call"));
        if (a.isFinished()) return true; // late event after timeout or completion: recorded, no effect
        WellnessCheckin c = checkins.findForUpdate(a.getCheckinId()).orElseThrow();
        Instant now = clock.instant();
        switch (event) {
            case RINGING -> { }
            case ANSWERED -> {
                if (a.getAnsweredAt() == null) {
                    a.answered(now);
                    attempts.saveAndFlush(a);
                    if (!c.getState().isTerminal()) {
                        c.moveTo(CheckinState.IN_CONVERSATION, now, null);
                        checkins.saveAndFlush(c);
                    }
                }
            }
            case COMPLETED -> {
                // Hang-up. If a conversation happened, the session decides the outcome; otherwise no meaningful response.
                finishConversation(a, c, now);
            }
            default -> {
                a.finish(CallOutcome.valueOf(event.name()), event.name(), now);
                attempts.saveAndFlush(a);
                afterFailedAttempt(c, a, now);
            }
        }
        return true;
    }

    // ---------- 4. timeout: no webhook ever arrived ----------

    @Transactional
    public void onTimeout(UUID attemptId) {
        CallAttempt a = attempts.findForUpdate(attemptId).orElse(null);
        if (a == null || a.isFinished() || a.getAnsweredAt() != null) return;
        WellnessCheckin c = checkins.findForUpdate(a.getCheckinId()).orElseThrow();
        Instant now = clock.instant();
        // Unknown is a failure, never a success.
        a.finish(CallOutcome.UNKNOWN, "no status from provider before deadline", now);
        attempts.saveAndFlush(a);
        afterFailedAttempt(c, a, now);
    }

    private void afterFailedAttempt(WellnessCheckin c, CallAttempt a, Instant now) {
        if (c.getState().isTerminal()) return;
        boolean canRetry = a.getOutcome().retryable() && c.getAttemptsMade() < props.maxAttempts();
        if (canRetry) {
            c.moveTo(CheckinState.RETRY_WAIT, now, null);
            checkins.saveAndFlush(c);
            newAttempt(c, now);
            return;
        }
        String why = a.getOutcome() == CallOutcome.INVALID_NUMBER
                ? "Phone number appears invalid"
                : "No answer after " + c.getAttemptsMade() + " attempts (last: " + a.getOutcome() + ")";
        c.moveTo(CheckinState.UNREACHABLE, now, why);
        checkins.saveAndFlush(c);
        logUnconfirmedMedicines(c);
        incidents.open(c.getElderlyProfileId(), "REPEATED_UNANSWERED", "MEDIUM", "CHECKIN_ENGINE", c.getId(), why, null);
        // Phase 4 replaces this with the family notification ladder. Until then the care team sees it in
        // the "needs attention" list; it is never silently dropped.
        systemAudit("CHECKIN_UNREACHABLE", c, Map.of("attempts", c.getAttemptsMade(), "lastOutcome", a.getOutcome().name()));
    }

    // ---------- 5. conversation ----------

    public record ConversationTurn(String aiText, boolean ended, boolean emergency, List<String> matchedPhrases) {}

    @Transactional
    public ConversationTurn openConversation(String provider, String providerCallId) {
        CallAttempt a = attempts.findByProviderCall(provider, providerCallId).orElseThrow(() -> ApiException.notFound("Call"));
        if (a.getAnsweredAt() == null) throw ApiException.conflict("NOT_ANSWERED", "The call has not been answered");
        if (sessions.findByAttempt(a.getId()).isPresent()) throw ApiException.conflict("ALREADY_STARTED", "Conversation already started");
        WellnessCheckin c = checkins.findById(a.getCheckinId()).orElseThrow();
        ElderlyProfile senior = seniors.findLive(c.getElderlyProfileId()).orElseThrow();
        DialogueState st = new DialogueState();
        st.slot = c.getSlot();
        st.language = senior.getPreferredLanguage();
        st.name = senior.getPreferredName() + (senior.getHonorific() == null ? "" : " " + senior.getHonorific());
        for (var m : medications.dueFor(c.getElderlyProfileId(), doseDate(c, senior), c.getSlot())) {
            st.meds.add(new DialogueState.Med(m.id().toString(), m.spokenName()));
        }
        DialogueEngine.Turn t = dialogue.start(st);
        CallSession s = new CallSession(a.getId(), "AI_AGENT", dialogue.name(), senior.getPreferredLanguage());
        s.setState(json.writeValueAsString(st));
        sessions.saveAndFlush(s);
        return new ConversationTurn(t.text(), t.ended(), false, List.of());
    }

    @Transactional
    public ConversationTurn seniorSays(String provider, String providerCallId, String text) {
        CallAttempt a = attempts.findByProviderCall(provider, providerCallId)
                .flatMap(x -> attempts.findForUpdate(x.getId()))
                .orElseThrow(() -> ApiException.notFound("Call"));
        if (a.isFinished()) throw ApiException.conflict("CALL_ENDED", "This call has ended");
        CallSession s = sessions.findByAttempt(a.getId()).orElseThrow(() -> ApiException.conflict("NOT_STARTED", "Conversation not started"));
        WellnessCheckin c = checkins.findForUpdate(a.getCheckinId()).orElseThrow();
        DialogueState st = json.readValue(s.getState(), DialogueState.class);
        Instant now = clock.instant();

        SafetyRules.Result safety = SafetyRules.check(text);
        if (safety.level() == SafetyRules.Level.EMERGENCY) {
            // Act immediately, mid-call. Do not wait for the conversation or retries to finish.
            st.transcript.add(new DialogueState.Line("SENIOR", text));
            boolean selfHarm = !safety.selfHarm().isEmpty();
            String msg = selfHarm ? crisisMessage(st.language) : switch (st.language) {
                case "hi" -> "मैं अभी आपके परिवार और हमारी टीम को बता रही हूँ। अगर तुरंत मदद चाहिए तो 112 पर कॉल करें। हमारी टीम आपसे संपर्क करेगी।";
                case "en" -> "I'm alerting your family and our care team right now. If you need help immediately, please call 112. Our team will contact you.";
                default -> "Main abhi aapke parivaar aur hamari team ko bata rahi hoon. Agar turant madad chahiye to 112 par call kariye. Hamari team aapse sampark karegi.";
            };
            st.transcript.add(new DialogueState.Line("AI", msg));
            st.concerns.add("POSSIBLE_EMERGENCY: " + String.join(", ", safety.matched()));
            st.engaged = true;
            if (selfHarm) st.step = DialogueState.SUPPORT;
            s.flagDistress(safety.matched().toArray(String[]::new));
            s.setState(json.writeValueAsString(st));
            sessions.saveAndFlush(s);
            if (c.getState() != CheckinState.EMERGENCY_FLAGGED) {
                c.moveTo(CheckinState.EMERGENCY_FLAGGED, now, "Possible emergency said on call: " + String.join(", ", safety.matched()));
                checkins.saveAndFlush(c);
                systemAudit("EMERGENCY_FLAGGED", c, Map.of("phrases", safety.matched(), "source", "IN_CALL_RULES"));
            }
            // Same transaction: if the flag is saved, the incident and the family alerts are saved too.
            // Self-harm words and physical danger are separate alerts: only the second one asks a helper to go.
            if (selfHarm) {
                incidents.open(c.getElderlyProfileId(), IncidentService.UNUSUAL_DISTRESS, "CRITICAL", "AI_CALL", c.getId(),
                        "Said on the call: " + String.join(", ", safety.selfHarm()), null);
            }
            List<String> physical = safety.otherThanSelfHarm();
            if (!physical.isEmpty()) {
                incidents.open(c.getElderlyProfileId(), emergencyCategory(physical), "CRITICAL", "AI_CALL", c.getId(),
                        "Said on the call: " + String.join(", ", physical), null);
            }
            return new ConversationTurn(msg, false, true, safety.matched());
        }
        if (safety.level() == SafetyRules.Level.CONCERN) {
            st.concerns.add("CONCERN: " + String.join(", ", safety.matched()));
        }
        DialogueEngine.Turn t = dialogue.reply(st, text);
        s.setState(json.writeValueAsString(st));
        sessions.saveAndFlush(s);
        return new ConversationTurn(t.text(), t.ended(), false, safety.matched());
    }

    private void finishConversation(CallAttempt a, WellnessCheckin c, Instant now) {
        CallSession s = sessions.findByAttempt(a.getId()).orElse(null);
        DialogueState st = s == null ? null : json.readValue(s.getState(), DialogueState.class);
        boolean engaged = st != null && st.engaged;
        if (!engaged) {
            a.finish(a.getAnsweredAt() == null ? CallOutcome.NO_ANSWER : CallOutcome.NO_RESPONSE, "hung up without conversation", now);
            attempts.saveAndFlush(a);
            if (c.getState() != CheckinState.EMERGENCY_FLAGGED) afterFailedAttempt(c, a, now);
            return;
        }
        a.finish(CallOutcome.ANSWERED_ENGAGED, "completed", now);
        attempts.saveAndFlush(a);

        List<String> concerns = new ArrayList<>(st.concerns);
        if (st.meds.isEmpty()) {
            if ("UNABLE_TO_CONFIRM".equals(st.medicines) || "UNSURE".equals(st.medicines)) concerns.add("MEDICINE_NOT_CONFIRMED");
            if ("NOT_TAKEN".equals(st.medicines)) concerns.add("MEDICINE_NOT_TAKEN");
            if ("SKIPPED_PER_DOCTOR".equals(st.medicines)) concerns.add("MEDICINE_SKIPPED_PER_DOCTOR (as reported, please verify)");
        } else {
            for (DialogueState.Med m : st.meds) {
                String r = st.medResults.getOrDefault(m.id, "UNABLE_TO_CONFIRM");
                switch (r) {
                    case "NOT_TAKEN" -> concerns.add("MEDICINE_NOT_TAKEN: " + m.name);
                    case "UNSURE", "UNABLE_TO_CONFIRM" -> concerns.add("MEDICINE_NOT_CONFIRMED: " + m.name);
                    case "SKIPPED_PER_DOCTOR" -> concerns.add("MEDICINE_SKIPPED_PER_DOCTOR: " + m.name + " (as reported, please verify)");
                    default -> { }
                }
            }
            if (st.medResults.size() < st.meds.size()) st.medicines = ScriptedDialogueEngine.overall(withMissing(st));
        }
        logCallMedicines(c, st);
        String summary = summarize(st);
        boolean keepTranscript = consent.isGranted(c.getElderlyProfileId(), ConsentPurpose.CALL_RECORDING);
        if (keepTranscript) {
            s.setTranscript(json.writeValueAsString(st.transcript), now.plus(Duration.ofDays(props.transcriptRetentionDays())));
        }
        s.finish(summary, st.wellbeing, st.helpRequested, st.medicines, concerns.toArray(String[]::new), now);
        sessions.saveAndFlush(s);

        if (st.helpRequested || st.humanRequested) {
            incidents.open(c.getElderlyProfileId(), "EXPLICIT_HELP_REQUEST", "MEDIUM", "AI_CALL", c.getId(),
                    st.humanRequested ? "Asked to speak to a person" : "Asked for help on the check-in call", null);
        }
        if (c.getState() == CheckinState.EMERGENCY_FLAGGED) return; // stays flagged for humans
        boolean concern = st.helpRequested || st.humanRequested || st.optOutRequested || "POOR".equals(st.wellbeing)
                || concerns.stream().anyMatch(x -> x.startsWith("CONCERN") || x.startsWith("MEDICINE_"));
        c.moveTo(concern ? CheckinState.COMPLETED_WITH_CONCERN : CheckinState.COMPLETED, now, summary);
        checkins.saveAndFlush(c);
        systemAudit(concern ? "CHECKIN_COMPLETED_WITH_CONCERN" : "CHECKIN_COMPLETED", c, Map.of("medicines", st.medicines));
    }

    private static String summarize(DialogueState st) {
        List<String> parts = new ArrayList<>();
        parts.add("Feeling: " + st.wellbeing.toLowerCase());
        parts.add("Medicine: " + st.medicines.toLowerCase().replace('_', ' '));
        if (st.helpRequested) parts.add("asked for help");
        if (st.humanRequested) parts.add("asked to speak to a person");
        if (st.optOutRequested) parts.add("asked us to stop calling");
        if (!st.unanswered.isEmpty()) parts.add("unanswered: " + String.join(", ", st.unanswered).toLowerCase());
        return String.join("; ", parts);
    }

    /** Tele-MANAS (14416) is the Government of India's free, 24x7 mental health line. 112 is for immediate danger. */
    private static String crisisMessage(String language) {
        return switch (language) {
            case "hi" -> "आपने मुझे बताया, यह बहुत अच्छा किया। आप अकेले नहीं हैं। मैं अभी आपके परिवार और हमारी टीम को बता रही हूँ। आप अभी टेली-मानस पर 14416 पर बात कर सकते हैं, यह दिन-रात खुला और मुफ़्त है। अगर आप अभी खतरे में हैं तो 112 पर कॉल करें। क्या अभी आपके साथ कोई है?";
            case "en" -> "I'm so glad you told me. You are not alone. I'm letting your family and our care team know right now. You can talk to Tele-MANAS on 14416 at any time, day or night, for free. If you are in danger right now, please call 112. Is someone with you?";
            default -> "Aapne mujhe bataya, yeh bahut accha kiya. Aap akele nahi hain. Main abhi aapke parivaar aur hamari team ko bata rahi hoon. Aap abhi Tele-MANAS par 14416 par baat kar sakte hain, yeh din-raat khula aur free hai. Agar aap abhi khatre mein hain to 112 par call kariye. Kya abhi aapke saath koi hai?";
        };
    }

    static String emergencyCategory(List<String> phrases) {
        String all = String.join(" ", phrases);
        if (all.matches(".*(gir |gir$|fell|fall|slipped|phisal|fisal|गिर|फिसल).*") || all.contains("gir")) return "REPORTED_FALL";
        if (all.matches(".*(bachao|help me|emergency|ambulance|बचाओ|एम्बुलेंस).*")) return "EXPLICIT_HELP_REQUEST";
        return "SEVERE_DISCOMFORT";
    }

    private LocalDate doseDate(WellnessCheckin c, ElderlyProfile senior) {
        return c.getScheduledFor().atZone(ZoneId.of(senior.getTimezone())).toLocalDate();
    }

    private static List<String> withMissing(DialogueState st) {
        List<String> all = new ArrayList<>();
        for (DialogueState.Med m : st.meds) all.add(st.medResults.getOrDefault(m.id, "UNABLE_TO_CONFIRM"));
        return all;
    }

    /** Every medicine due in this slot gets a row; one never asked about is UNABLE_TO_CONFIRM, never "taken". */
    private void logCallMedicines(WellnessCheckin c, DialogueState st) {
        if (st.meds.isEmpty()) return;
        ElderlyProfile senior = seniors.findLive(c.getElderlyProfileId()).orElseThrow();
        Map<UUID, String> statuses = new LinkedHashMap<>();
        for (DialogueState.Med m : st.meds) statuses.put(UUID.fromString(m.id), st.medResults.getOrDefault(m.id, "UNABLE_TO_CONFIRM"));
        medications.recordFromCall(c.getElderlyProfileId(), c.getId(), doseDate(c, senior), c.getSlot(), statuses);
    }

    private void logUnconfirmedMedicines(WellnessCheckin c) {
        ElderlyProfile senior = seniors.findLive(c.getElderlyProfileId()).orElse(null);
        if (senior == null) return;
        LocalDate d = doseDate(c, senior);
        Map<UUID, String> statuses = new LinkedHashMap<>();
        for (var m : medications.dueFor(c.getElderlyProfileId(), d, c.getSlot())) statuses.put(m.id(), "UNABLE_TO_CONFIRM");
        medications.recordFromCall(c.getElderlyProfileId(), null, d, c.getSlot(), statuses);
    }

    private void systemAudit(String action, WellnessCheckin c, Map<String, ?> details) {
        audit.recordSystem(new Entry(null, action, "wellness_checkin", c.getId().toString(), c.getElderlyProfileId(), null, details));
    }
}
