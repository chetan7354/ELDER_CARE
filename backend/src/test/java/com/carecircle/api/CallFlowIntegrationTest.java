package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.jobs.JobRunner;
import com.carecircle.api.telephony.SimulatorTelephonyProvider;
import com.carecircle.api.telephony.TelephonyProvider;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The brief's calling scenarios, driven through the phone simulator (the same code path a real
 * provider webhook uses) with a controllable clock.
 */
class CallFlowIntegrationTest extends IntegrationTestBase {
    @Autowired JobRunner runner;
    @Autowired TelephonyProvider telephony;

    Session son;
    Session ops;
    UUID senior;
    UUID checkin;

    @BeforeEach
    void activeSeniorWithConsent() throws Exception {
        son = registerFamily("Amit", "amit@example.com");
        senior = createSenior(son);
        ops = staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA);
        grant("SCHEDULED_CALLS", "GRANTED");
    }

    @AfterEach
    void restoreTelephony() {
        ((SimulatorTelephonyProvider) telephony).setOutage(false);
    }

    @Test
    void consentCreatesDefaultScheduleAndUpcomingCheckins() throws Exception {
        perform(son, get("/api/v1/seniors/" + senior + "/call-schedules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].slot").value("MORNING"))
                .andExpect(jsonPath("$[0].localTime").value("09:00:00"));
        Long planned = jdbc.queryForObject("select count(*) from wellness_checkins where elderly_profile_id = ?", Long.class, senior);
        assertThat(planned).isGreaterThanOrEqualTo(3);
        Long jobs = jdbc.queryForObject("select count(*) from jobs where type = 'START_CHECKIN'", Long.class);
        assertThat(jobs).isEqualTo(planned);
    }

    // Scenario 1
    @Test
    void seniorAnswersNormally() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        String first = JsonPath.read(simPost("/calls/" + call + "/conversation", Map.of()), "$.aiText");
        assertThat(first).contains("Sharma ji");
        say(call, "Main theek hoon, shukriya");
        say(call, "Haan, neend achhi aayi");
        say(call, "Haan, le li");
        String last = say(call, "Nahi, kuch nahi chahiye");
        assertThat((Boolean) JsonPath.read(last, "$.ended")).isTrue();
        event(call, "COMPLETED");

        String body = mine(son);
        assertThat((String) JsonPath.read(body, "$.state")).isEqualTo("COMPLETED");
        assertThat((String) JsonPath.read(body, "$.medicines")).isEqualTo("TAKEN_CONFIRMED");
        assertThat((String) JsonPath.read(body, "$.wellbeing")).isEqualTo("GOOD");
        assertThat((String) JsonPath.read(body, "$.attempts[0].outcome")).isEqualTo("ANSWERED_ENGAGED");
        // No CALL_RECORDING consent → no transcript stored.
        assertThat(jdbc.queryForObject("select count(*) from call_sessions where transcript is not null", Long.class)).isZero();
    }

    // Scenarios 2, 3, 4, 5
    @Test
    void noAnswerBusySwitchedOffNetworkFailureThenUnreachable() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "NO_ANSWER");
        assertState("RETRY_WAIT");
        // Attempt 2 is due 10 minutes after the scheduled time, not before.
        assertThat(runner.runOnce()).isZero();
        assertThat(openCalls()).isEmpty();

        clock.advance(Duration.ofMinutes(10));
        runner.runOnce();
        String call2 = openCalls().get(0);
        assertThat(call2).isNotEqualTo(call);
        assertState("CALLING"); // only now, when attempt 2 is actually dialled
        event(call2, "SWITCHED_OFF");

        clock.advance(Duration.ofMinutes(15));
        runner.runOnce();
        event(openCalls().get(0), "NETWORK_FAILURE");

        clock.advance(Duration.ofMinutes(20));
        runner.runOnce();
        event(openCalls().get(0), "BUSY");

        assertState("UNREACHABLE");
        assertThat(jdbc.queryForObject("select count(*) from call_attempts", Long.class)).isEqualTo(4);
        perform(ops, get("/api/v1/ops/attention"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].state").value("UNREACHABLE"))
                .andExpect(jsonPath("$[0].note").value("No answer after 4 attempts (last: BUSY)"));
        // Nothing more is dialled.
        clock.advance(Duration.ofHours(1));
        runner.runOnce();
        assertThat(openCalls()).isEmpty();

        // A human resolves it, with a note.
        perform(ops, post("/api/v1/ops/attention/" + checkin + "/resolve"), Map.of("note", "Called son; father was at temple, phone at home"))
                .andExpect(status().isOk());
        perform(ops, get("/api/v1/ops/attention")).andExpect(jsonPath("$.length()").value(0));
        assertThat(auditCount("CHECKIN_UNREACHABLE")).isEqualTo(1);
    }

    @Test
    void invalidNumberIsNotRetried() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "INVALID_NUMBER");
        assertState("UNREACHABLE");
        clock.advance(Duration.ofHours(1));
        runner.runOnce();
        assertThat(jdbc.queryForObject("select count(*) from call_attempts", Long.class)).isEqualTo(1);
    }

    // Scenario 12
    @Test
    void duplicateWebhookIsIgnored() throws Exception {
        String call = startCheckinAndGetCall();
        String first = simPost("/calls/" + call + "/events", Map.of("event", "NO_ANSWER", "eventId", "evt-1"));
        String second = simPost("/calls/" + call + "/events", Map.of("event", "NO_ANSWER", "eventId", "evt-1"));
        assertThat((Boolean) JsonPath.read(first, "$.applied")).isTrue();
        assertThat((Boolean) JsonPath.read(second, "$.duplicate")).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from call_attempts", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from provider_webhook_events", Long.class)).isEqualTo(1);
    }

    @Test
    void missingWebhookIsTreatedAsFailureNeverSuccess() throws Exception {
        startCheckinAndGetCall();
        clock.advance(Duration.ofSeconds(181));
        runner.runOnce();
        String outcome = jdbc.queryForObject("select outcome from call_attempts where attempt_number = 1", String.class);
        assertThat(outcome).isEqualTo("UNKNOWN");
        assertState("RETRY_WAIT");
    }

    // Scenario 17
    @Test
    void telecomOutageRetriesAndNeverReportsSuccess() throws Exception {
        ((SimulatorTelephonyProvider) telephony).setOutage(true);
        String body = simPost("/checkins", Map.of("seniorId", senior.toString(), "slot", "MORNING"));
        checkin = UUID.fromString(JsonPath.read(body, "$.checkinId"));
        assertThat(jdbc.queryForObject("select outcome from call_attempts where attempt_number = 1", String.class))
                .isEqualTo("PROVIDER_ERROR");
        ((SimulatorTelephonyProvider) telephony).setOutage(false);
        clock.advance(Duration.ofMinutes(10));
        runner.runOnce();
        assertThat(openCalls()).hasSize(1);
        assertState("CALLING");
    }

    // Scenario 15
    @Test
    void withdrawnConsentStopsCalls() throws Exception {
        grant("SCHEDULED_CALLS", "WITHDRAWN");
        String body = simPost("/checkins", Map.of("seniorId", senior.toString(), "slot", "EVENING"));
        checkin = UUID.fromString(JsonPath.read(body, "$.checkinId"));
        assertState("SKIPPED_PAUSED", "SKIPPED_NO_CONSENT");
        assertThat(openCalls()).isEmpty();
        // Already-planned scheduled check-ins are skipped too when their time comes.
        clock.advance(Duration.ofHours(30));
        for (int i = 0; i < 5; i++) runner.runOnce();
        assertThat(jdbc.queryForObject("select count(*) from call_attempts where requested_at is not null", Long.class)).isZero();
    }

    @Test
    void consentWithdrawnBetweenStartAndDialIsRespected() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "NO_ANSWER");
        grant("SCHEDULED_CALLS", "WITHDRAWN");
        clock.advance(Duration.ofMinutes(10));
        runner.runOnce();
        assertThat(openCalls()).isEmpty();
        assertState("SKIPPED_NO_CONSENT");
    }

    // Scenario 11
    @Test
    void explicitEmergencyIsFlaggedImmediatelyMidCall() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        String reply = say(call, "Main bathroom mein gir gaya hoon, uth nahi pa raha");
        assertThat((Boolean) JsonPath.read(reply, "$.emergency")).isTrue();
        assertThat((String) JsonPath.read(reply, "$.aiText")).contains("112");
        // Flagged before the call even ends.
        assertState("EMERGENCY_FLAGGED");
        perform(ops, get("/api/v1/ops/attention")).andExpect(jsonPath("$[0].state").value("EMERGENCY_FLAGGED"));
        event(call, "COMPLETED");
        assertState("EMERGENCY_FLAGGED");
        assertThat(auditCount("EMERGENCY_FLAGGED")).isEqualTo(1);
    }

    @Test
    void selfHarmWordsGetACrisisLineAndEndTheUsualQuestions() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        String reply = say(call, "Mar jana chahti hoon, jeene ka mann nahi hai");
        assertThat((Boolean) JsonPath.read(reply, "$.emergency")).isTrue();
        assertThat((String) JsonPath.read(reply, "$.aiText")).contains("14416").contains("112");
        assertState("EMERGENCY_FLAGGED");

        String next = say(call, "Nahi, main akeli hoon");
        assertThat((String) JsonPath.read(next, "$.aiText")).contains("14416").doesNotContain("neend").doesNotContain("dawai");
        assertThat((Boolean) JsonPath.read(next, "$.ended")).isTrue();
        event(call, "COMPLETED");
        assertState("EMERGENCY_FLAGGED");
    }

    // Scenario 14
    @Test
    void medicineNotConfirmedIsAConcernNotAnAssumption() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        say(call, "theek hoon");
        say(call, "haan");
        say(call, "pata nahi, yaad nahi");
        say(call, "nahi");
        event(call, "COMPLETED");
        String body = mine(son);
        assertThat((String) JsonPath.read(body, "$.medicines")).isEqualTo("UNSURE");
        assertThat((String) JsonPath.read(body, "$.state")).isEqualTo("COMPLETED_WITH_CONCERN");
    }

    @Test
    void answeredButSilentIsNoResponseAndRetried() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        say(call, "");
        say(call, "");
        event(call, "COMPLETED");
        assertThat(jdbc.queryForObject("select outcome from call_attempts where attempt_number = 1", String.class)).isEqualTo("NO_RESPONSE");
        assertState("RETRY_WAIT");
    }

    @Test
    void seniorCanAskToStopCallsAndItIsFlaggedForTheTeam() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        String r = say(call, "Mujhe ab call mat karo");
        assertThat((Boolean) JsonPath.read(r, "$.ended")).isTrue();
        event(call, "COMPLETED");
        assertState("COMPLETED_WITH_CONCERN");
        perform(ops, get("/api/v1/ops/attention")).andExpect(jsonPath("$[0].concerns[0]").value("SENIOR_ASKED_TO_STOP_CALLS"));
    }

    @Test
    void familyWithoutHealthPermissionSeesStatusButNotSummary() throws Exception {
        String call = startCheckinAndGetCall();
        event(call, "ANSWERED");
        simPost("/calls/" + call + "/conversation", Map.of());
        say(call, "thoda dard hai ghutne mein");
        event(call, "COMPLETED");
        String token = JsonPath.read(perform(son, post("/api/v1/seniors/" + senior + "/invitations"),
                Map.of("email", "neha@example.com", "relationship", "DAUGHTER")).andReturn().getResponse().getContentAsString(), "$.token");
        Session daughter = registerFamily("Neha", "neha@example.com");
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token)).andExpect(status().isOk());
        String body = mine(daughter);
        assertThat((String) JsonPath.read(body, "$.state")).isEqualTo("COMPLETED_WITH_CONCERN");
        assertThat((Object) JsonPath.read(body, "$.summary")).isNull();
        assertThat((Object) JsonPath.read(body, "$.medicines")).isNull();
        assertThat((String) JsonPath.read(mine(son), "$.medicines")).isNotNull(); // he has health access
        assertThat((Boolean) JsonPath.read(body, "$.summaryHidden")).isTrue();
    }

    @Test
    void simulatorIsStaffOnly() throws Exception {
        perform(son, get("/api/v1/simulator/calls")).andExpect(status().isForbidden());
        perform(son, get("/api/v1/ops/attention")).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    /** This test's check-in, as the given family member sees it. */
    private String mine(Session who) throws Exception {
        String body = perform(who, get("/api/v1/seniors/" + senior + "/checkins")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> match = JsonPath.read(body, "$[?(@.id=='" + checkin + "')]");
        assertThat(match).hasSize(1);
        return json.writeValueAsString(match.get(0));
    }

    private void grant(String purpose, String status) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("purpose", purpose);
        m.put("status", status);
        m.put("grantedByType", "SENIOR");
        m.put("method", "VERBAL_CALL");
        m.put("evidenceRef", "test-call");
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), m).andExpect(status().isCreated());
    }

    private String startCheckinAndGetCall() throws Exception {
        String body = simPost("/checkins", Map.of("seniorId", senior.toString(), "slot", "MORNING"));
        checkin = UUID.fromString(JsonPath.read(body, "$.checkinId"));
        List<String> calls = openCalls();
        assertThat(calls).hasSize(1);
        return calls.get(0);
    }

    private List<String> openCalls() throws Exception {
        String body = perform(ops, get("/api/v1/simulator/calls")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[*].callId");
    }

    private void event(String call, String event) throws Exception {
        simPost("/calls/" + call + "/events", Map.of("event", event));
    }

    private String say(String call, String text) throws Exception {
        return simPost("/calls/" + call + "/say", Map.of("text", text));
    }

    private String simPost(String path, Object body) throws Exception {
        return perform(ops, post("/api/v1/simulator" + path), body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void assertState(String... allowed) {
        String s = jdbc.queryForObject("select state from wellness_checkins where id = ?", String.class, checkin);
        assertThat(s).isIn((Object[]) allowed);
    }
}
