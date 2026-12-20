package com.carecircle.api.consent;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.care.SeniorStatus;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.consent.ConsentDtos.*;
import com.carecircle.api.identity.User;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consent belongs to the senior (the data principal), not to the paying family member.
 * Family members can see consent state but cannot record it on the senior's behalf. Staff record
 * consent from a verbal call or written form, with evidence. A legal guardian may consent only when
 * the senior cannot, and the guardian must be named.
 */
@Service
public class ConsentService {
    private final ConsentRecordRepository records;
    private final ElderlyProfileRepository seniors;
    private final AccessPolicy access;
    private final AuditService audit;
    private final Clock clock;
    private final org.springframework.context.ApplicationEventPublisher events;

    public ConsentService(ConsentRecordRepository records, ElderlyProfileRepository seniors, AccessPolicy access,
                          AuditService audit, Clock clock, org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.records = records;
        this.seniors = seniors;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public ConsentOverview record(User user, UUID seniorId, RecordConsentRequest req) {
        if (!user.getRole().isStaff()) {
            throw ApiException.forbidden("Consent must come from the senior and is recorded by the care team");
        }
        ElderlyProfile senior = access.require(user, seniorId, Capability.VIEW).senior();
        if ("LEGAL_GUARDIAN".equals(req.grantedByType()) && (req.guardianName() == null || req.guardianName().isBlank())) {
            throw ApiException.badRequest("GUARDIAN_NAME_REQUIRED", "Name the legal guardian giving consent");
        }
        ConsentRecord rec = new ConsentRecord(seniorId, req.purpose(), req.status(), req.grantedByType(), req.method(),
                req.evidenceRef().trim(), req.scriptVersion(), blankToNull(req.guardianName()), blankToNull(req.notes()),
                user.getId(), clock.instant());
        records.saveAndFlush(rec);
        audit.record(Entry.of(user.getId(), "CONSENT_RECORDED", "consent_record", rec.getId(), seniorId)
                .withDetails(Map.of("purpose", req.purpose().name(), "status", req.status(),
                        "grantedByType", req.grantedByType(), "method", req.method())));

        if (req.purpose() == ConsentPurpose.SCHEDULED_CALLS) {
            SeniorStatus before = senior.getStatus();
            SeniorStatus after = before;
            if ("GRANTED".equals(req.status()) && (before == SeniorStatus.PENDING_CONSENT || before == SeniorStatus.PAUSED)) {
                after = SeniorStatus.ACTIVE;
            } else if (!"GRANTED".equals(req.status()) && before == SeniorStatus.ACTIVE) {
                after = SeniorStatus.PAUSED;
            }
            if (after != before) {
                senior.setStatus(after);
                seniors.saveAndFlush(senior);
                audit.record(Entry.of(user.getId(), "SENIOR_STATUS_CHANGED", "elderly_profile", seniorId, seniorId)
                        .withDetails(Map.of("from", before.name(), "to", after.name(), "reason", "SCHEDULED_CALLS consent " + req.status())));
                if (after == SeniorStatus.ACTIVE) {
                    events.publishEvent(new com.carecircle.api.care.SeniorActivatedEvent(seniorId, user.getId()));
                }
            }
        }
        return overview(senior);
    }

    @Transactional
    public ConsentOverview get(User user, UUID seniorId) {
        ElderlyProfile senior = access.require(user, seniorId, Capability.VIEW).senior();
        return overview(senior);
    }

    /** For other modules (scheduling, calls): is this purpose currently granted? */
    @Transactional(readOnly = true)
    public boolean isGranted(UUID seniorId, ConsentPurpose purpose) {
        return records.history(seniorId).stream()
                .filter(r -> r.getPurpose() == purpose)
                .findFirst()
                .map(r -> "GRANTED".equals(r.getStatus()))
                .orElse(false);
    }

    private ConsentOverview overview(ElderlyProfile senior) {
        List<ConsentRecord> history = records.history(senior.getId());
        Map<ConsentPurpose, ConsentRecord> latest = new EnumMap<>(ConsentPurpose.class);
        for (ConsentRecord r : history) latest.putIfAbsent(r.getPurpose(), r);
        List<PurposeState> current = new ArrayList<>();
        for (ConsentPurpose p : ConsentPurpose.values()) {
            ConsentRecord r = latest.get(p);
            current.add(r == null ? new PurposeState(p, "NOT_RECORDED", null) : new PurposeState(p, r.getStatus(), r.getRecordedAt()));
        }
        List<ConsentEntry> entries = history.stream()
                .map(r -> new ConsentEntry(r.getId(), r.getPurpose(), r.getStatus(), r.getGrantedByType(), r.getMethod(),
                        r.getEvidenceRef(), r.getScriptVersion(), r.getGuardianName(), r.getNotes(), r.getRecordedBy(),
                        r.getRecordedAt()))
                .toList();
        return new ConsentOverview(senior.getId(), senior.getStatus().name(), current, entries);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
