package com.carecircle.api.medications;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.User;
import com.carecircle.api.medications.MedicationDtos.*;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Medicines are health data: viewing needs VIEW_HEALTH, changing needs EDIT_HEALTH (primary or a member
 * allowed to manage medicines, with health access; staff need HEALTH_DATA). Medicine names, doses and
 * notes are never written to the audit log, only ids and statuses.
 */
@Service
public class MedicationService {
    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final AuditService audit;
    private final Clock clock;
    private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");

    public MedicationService(JdbcClient jdbc, AccessPolicy access, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    private static final String SELECT = """
            select id, name, spoken_name, dosage_text, instructions, prescriber_name, prescriber_phone, slots,
                   start_date, end_date, status, stopped_reason, updated_at, version
            from medications where deleted_at is null
            """;

    @Transactional
    public List<MedicationView> list(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.VIEW_HEALTH);
        return jdbc.sql(SELECT + " and elderly_profile_id = :s order by status, name")
                .param("s", seniorId).query(MedicationService::view).list();
    }

    @Transactional
    public MedicationView create(User user, UUID seniorId, MedicationRequest r) {
        access.require(user, seniorId, Capability.EDIT_HEALTH);
        validateDates(r);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into medications (id, elderly_profile_id, name, spoken_name, dosage_text, instructions, prescriber_name,
                    prescriber_phone, slots, start_date, end_date, created_by)
                values (:id, :s, :name, :spoken, :dose, :instr, :pname, :pphone, :slots, :start, :end, :by)
                """).param("id", id).param("s", seniorId).params(fields(r)).param("by", user.getId()).update();
        audit.record(Entry.of(user.getId(), "MEDICATION_ADDED", "medication", id, seniorId)
                .withDetails(Map.of("slots", r.slots())));
        return get(id);
    }

    @Transactional
    public MedicationView update(User user, UUID seniorId, UUID medId, MedicationRequest r) {
        access.require(user, seniorId, Capability.EDIT_HEALTH);
        validateDates(r);
        if (r.version() == null) throw ApiException.badRequest("VERSION_REQUIRED", "version is required when editing");
        requireOwned(seniorId, medId);
        int n = jdbc.sql("""
                update medications set name = :name, spoken_name = :spoken, dosage_text = :dose, instructions = :instr,
                    prescriber_name = :pname, prescriber_phone = :pphone, slots = :slots, start_date = :start, end_date = :end,
                    updated_by = :by, updated_at = now(), version = version + 1
                where id = :id and version = :v and deleted_at is null
                """).params(fields(r)).param("by", user.getId()).param("id", medId).param("v", r.version()).update();
        if (n == 0) throw ApiException.conflict("STALE_UPDATE", "Someone else changed this medicine. Reload and try again.");
        audit.record(Entry.of(user.getId(), "MEDICATION_UPDATED", "medication", medId, seniorId)
                .withDetails(Map.of("slots", r.slots())));
        return get(medId);
    }

    @Transactional
    public MedicationView stop(User user, UUID seniorId, UUID medId, StopRequest r) {
        access.require(user, seniorId, Capability.EDIT_HEALTH);
        requireOwned(seniorId, medId);
        jdbc.sql("""
                update medications set status = 'STOPPED', stopped_reason = :r, updated_by = :by, updated_at = now(), version = version + 1
                where id = :id and status = 'ACTIVE'
                """).param("r", r.reason()).param("by", user.getId()).param("id", medId).update();
        audit.record(Entry.of(user.getId(), "MEDICATION_STOPPED", "medication", medId, seniorId));
        return get(medId);
    }

    @Transactional
    public List<DoseView> history(User user, UUID seniorId, int days) {
        access.require(user, seniorId, Capability.VIEW_HEALTH);
        LocalDate from = LocalDate.ofInstant(clock.instant(), IST).minusDays(Math.min(Math.max(days, 1), 90) - 1);
        return jdbc.sql("""
                select l.id, l.medication_id, m.name, l.dose_date, l.slot, l.status, l.source, u.full_name, l.note, l.recorded_at
                from medication_logs l join medications m on m.id = l.medication_id left join users u on u.id = l.recorded_by
                where l.elderly_profile_id = :s and l.dose_date >= :from
                order by l.dose_date desc, case l.slot when 'EVENING' then 0 when 'AFTERNOON' then 1 else 2 end, m.name
                """).param("s", seniorId).param("from", from)
                .query((rs, i) -> new DoseView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getTimestamp(10).toInstant()))
                .list();
    }

    /** A family member or staff records what they verified themselves (e.g. they phoned the parent). Overrides an AI answer. */
    @Transactional
    public DoseView recordDose(User user, UUID seniorId, UUID medId, DoseRequest r) {
        access.require(user, seniorId, Capability.EDIT_HEALTH);
        requireOwned(seniorId, medId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), IST);
        if (r.doseDate().isAfter(today)) throw ApiException.badRequest("FUTURE_DOSE", "You can't record a dose for a future date");
        String source = user.getRole().isStaff() ? "STAFF" : "FAMILY";
        jdbc.sql("""
                insert into medication_logs (id, medication_id, elderly_profile_id, dose_date, slot, status, source, recorded_by, note)
                values (:id, :m, :s, :d, :slot, :st, :src, :by, :note)
                on conflict (medication_id, dose_date, slot) do update set status = excluded.status, source = excluded.source,
                    recorded_by = excluded.recorded_by, note = excluded.note, updated_at = now()
                """).param("id", UUID.randomUUID()).param("m", medId).param("s", seniorId).param("d", r.doseDate())
                .param("slot", r.slot()).param("st", r.status()).param("src", source).param("by", user.getId())
                .param("note", r.note()).update();
        audit.record(Entry.of(user.getId(), "MEDICATION_DOSE_RECORDED", "medication", medId, seniorId)
                .withDetails(Map.of("status", r.status(), "slot", r.slot(), "date", r.doseDate().toString())));
        return history(user, seniorId, 90).stream()
                .filter(d -> d.medicationId().equals(medId) && d.doseDate().equals(r.doseDate()) && d.slot().equals(r.slot()))
                .findFirst().orElseThrow();
    }

    // ---------- used by the call engine (system, no user) ----------

    public List<DueMedicine> dueFor(UUID seniorId, LocalDate date, String slot) {
        return jdbc.sql("""
                select id, coalesce(nullif(spoken_name, ''), name) from medications
                where elderly_profile_id = :s and deleted_at is null and status = 'ACTIVE' and :slot = any(slots)
                  and start_date <= :d and (end_date is null or end_date >= :d)
                order by created_at
                """).param("s", seniorId).param("slot", slot).param("d", date)
                .query((rs, i) -> new DueMedicine(rs.getObject(1, UUID.class), rs.getString(2))).list();
    }

    /**
     * Writes the call's answer for each due medicine. Never overwrites something a person recorded.
     * Must run inside the caller's transaction.
     */
    public void recordFromCall(UUID seniorId, UUID checkinId, LocalDate date, String slot, Map<UUID, String> statuses) {
        statuses.forEach((medId, status) -> jdbc.sql("""
                insert into medication_logs (id, medication_id, elderly_profile_id, checkin_id, dose_date, slot, status, source)
                values (:id, :m, :s, :c, :d, :slot, :st, :src)
                on conflict (medication_id, dose_date, slot) do update set status = excluded.status, checkin_id = excluded.checkin_id,
                    source = excluded.source, updated_at = now()
                where medication_logs.source in ('AI_CALL', 'SYSTEM')
                """).param("id", UUID.randomUUID()).param("m", medId).param("s", seniorId).param("c", checkinId)
                .param("d", date).param("slot", slot).param("st", status)
                .param("src", checkinId == null ? "SYSTEM" : "AI_CALL").update());
    }

    // ---------- helpers ----------

    private MedicationView get(UUID id) {
        return jdbc.sql(SELECT + " and id = :id").param("id", id).query(MedicationService::view).single();
    }

    private void requireOwned(UUID seniorId, UUID medId) {
        boolean ok = jdbc.sql("select count(*) from medications where id = :id and elderly_profile_id = :s and deleted_at is null")
                .param("id", medId).param("s", seniorId).query(Long.class).single() > 0;
        if (!ok) throw ApiException.notFound("Medicine");
    }

    private static void validateDates(MedicationRequest r) {
        if (r.endDate() != null && r.endDate().isBefore(r.startDate())) {
            throw ApiException.badRequest("INVALID_DATES", "End date must be on or after the start date");
        }
    }

    private static Map<String, Object> fields(MedicationRequest r) {
        java.util.HashMap<String, Object> m = new java.util.HashMap<>();
        m.put("name", r.name().trim());
        m.put("spoken", blank(r.spokenName()));
        m.put("dose", blank(r.dosageText()));
        m.put("instr", blank(r.instructions()));
        m.put("pname", blank(r.prescriberName()));
        m.put("pphone", blank(r.prescriberPhone()));
        m.put("slots", r.slots().stream().distinct().toArray(String[]::new));
        m.put("start", r.startDate());
        m.put("end", r.endDate());
        return m;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static MedicationView view(ResultSet rs, int i) throws SQLException {
        Array a = rs.getArray("slots");
        List<String> slots = a == null ? List.of() : Arrays.asList((String[]) a.getArray());
        Instant updated = rs.getTimestamp("updated_at").toInstant();
        return new MedicationView(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("spoken_name"),
                rs.getString("dosage_text"), rs.getString("instructions"), rs.getString("prescriber_name"),
                rs.getString("prescriber_phone"), slots, rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class), rs.getString("status"), rs.getString("stopped_reason"),
                updated, rs.getLong("version"));
    }
}
