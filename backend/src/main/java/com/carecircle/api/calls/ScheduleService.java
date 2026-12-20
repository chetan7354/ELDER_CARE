package com.carecircle.api.calls;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.care.SeniorStatus;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import com.carecircle.api.jobs.JobQueue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleService {
    public static final Map<String, LocalTime> DEFAULTS = Map.of(
            "MORNING", LocalTime.of(9, 0), "AFTERNOON", LocalTime.of(14, 0), "EVENING", LocalTime.of(20, 0));

    public record ScheduleView(UUID id, String slot, LocalTime localTime, List<Short> daysOfWeek, boolean enabled, long version) {}
    public record ScheduleUpdate(@NotNull @Pattern(regexp = "MORNING|AFTERNOON|EVENING") String slot,
                                 @NotNull LocalTime localTime, @NotEmpty List<Short> daysOfWeek, @NotNull Boolean enabled) {}

    private final CallScheduleRepository schedules;
    private final ElderlyProfileRepository seniors;
    private final AccessPolicy access;
    private final AuditService audit;
    private final JobQueue jobs;
    private final JdbcClient jdbc;
    private final CallProperties props;
    private final Clock clock;
    private final com.carecircle.api.jobs.JobProperties jobProps;

    public ScheduleService(CallScheduleRepository schedules, ElderlyProfileRepository seniors, AccessPolicy access,
                           AuditService audit, JobQueue jobs, JdbcClient jdbc, CallProperties props, Clock clock,
                           com.carecircle.api.jobs.JobProperties jobProps) {
        this.jobProps = jobProps;
        this.schedules = schedules;
        this.seniors = seniors;
        this.access = access;
        this.audit = audit;
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.props = props;
        this.clock = clock;
    }

    /** Creates the default 9 AM / 2 PM / 8 PM schedule if none exists. Idempotent. */
    @Transactional
    public void ensureDefaults(UUID seniorId, UUID by) {
        if (!schedules.findForSenior(seniorId).isEmpty()) return;
        DEFAULTS.forEach((slot, time) -> schedules.save(new CallSchedule(seniorId, slot, time, by)));
        schedules.flush();
    }

    @Transactional
    public List<ScheduleView> list(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.VIEW);
        return schedules.findForSenior(seniorId).stream().map(ScheduleService::view).toList();
    }

    @Transactional
    public List<ScheduleView> update(User user, UUID seniorId, List<ScheduleUpdate> updates) {
        var a = access.require(user, seniorId, Capability.VIEW);
        boolean allowed = a.isStaff() || a.relationship().map(r -> r.isPrimary() || r.canManageSchedule()).orElse(false);
        if (!allowed) throw ApiException.forbidden("You don't have permission to change the call schedule");
        ensureDefaults(seniorId, user.getId());
        List<CallSchedule> existing = schedules.findForSenior(seniorId);
        for (ScheduleUpdate u : updates) {
            if (u.daysOfWeek().stream().anyMatch(d -> d < 1 || d > 7)) {
                throw ApiException.badRequest("INVALID_DAYS", "Days of week must be 1 (Monday) to 7 (Sunday)");
            }
            CallSchedule s = existing.stream().filter(x -> x.getSlot().equals(u.slot())).findFirst().orElseThrow();
            s.setLocalTime(u.localTime().withSecond(0).withNano(0));
            s.setDaysOfWeek(u.daysOfWeek().stream().distinct().sorted().toArray(Short[]::new));
            s.setEnabled(u.enabled());
        }
        schedules.saveAllAndFlush(existing);
        audit.record(Entry.of(user.getId(), "CALL_SCHEDULE_UPDATED", "elderly_profile", seniorId, seniorId)
                .withDetails(Map.of("slots", updates.stream().map(ScheduleUpdate::slot).toList())));
        // Future check-ins already materialised keep their time; new ones follow the new schedule.
        return schedules.findForSenior(seniorId).stream().map(ScheduleService::view).toList();
    }

    /** Creates upcoming check-ins (and their start jobs) for every active senior. Safe to run repeatedly. */
    @Scheduled(fixedDelayString = "${app.calls.materialize-every-millis:300000}", initialDelay = 10_000)
    @Transactional
    public int materialize() {
        if (!jobsEnabled()) return 0;
        return materializeNow();
    }

    @Transactional
    public int materializeNow() {
        Instant now = clock.instant();
        Instant until = now.plus(Duration.ofHours(props.materializeHoursAhead()));
        int created = 0;
        for (ElderlyProfile p : seniors.findAll()) {
            if (p.isDeleted() || p.getStatus() != SeniorStatus.ACTIVE) continue;
            ZoneId zone = ZoneId.of(p.getTimezone());
            LocalDate today = now.atZone(zone).toLocalDate();
            for (CallSchedule s : schedules.findForSenior(p.getId())) {
                if (!s.isEnabled()) continue;
                for (int d = 0; d <= 2; d++) {
                    LocalDate day = today.plusDays(d);
                    if (!s.runsOn(day.getDayOfWeek().getValue())) continue;
                    Instant at = ZonedDateTime.of(day, s.getLocalTime(), zone).toInstant();
                    if (at.isBefore(now.minus(Duration.ofMinutes(5))) || at.isAfter(until)) continue;
                    if (createCheckin(p.getId(), s.getId(), s.getSlot(), at)) created++;
                }
            }
        }
        return created;
    }

    /** @return true if created. The unique (senior, scheduled_for) index makes this idempotent. */
    @Transactional
    public boolean createCheckin(UUID seniorId, UUID scheduleId, String slot, Instant at) {
        UUID id = UUID.randomUUID();
        int n = jdbc.sql("""
                insert into wellness_checkins (id, elderly_profile_id, call_schedule_id, slot, scheduled_for)
                values (:id, :senior, :schedule, :slot, :at)
                on conflict (elderly_profile_id, scheduled_for) do nothing
                """)
                .param("id", id).param("senior", seniorId).param("schedule", scheduleId).param("slot", slot)
                .param("at", java.sql.Timestamp.from(at)).update();
        if (n == 1) jobs.enqueue(CallEngine.JOB_START, Map.of("checkinId", id.toString()), at, "start:" + id);
        return n == 1;
    }

    /** Test/simulator helper: a check-in for right now, outside the regular schedule. */
    @Transactional
    public UUID createAdHocCheckin(User user, UUID seniorId, String slot) {
        if (user.getRole() != Role.ADMIN && user.getRole() != Role.OPS_AGENT) throw ApiException.forbidden("Staff only");
        access.require(user, seniorId, Capability.VIEW);
        Instant at = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        if (!createCheckin(seniorId, null, slot, at)) throw ApiException.conflict("CHECKIN_EXISTS", "A check-in already exists for this moment");
        audit.record(Entry.of(user.getId(), "ADHOC_CHECKIN_CREATED", "elderly_profile", seniorId, seniorId).withDetails(Map.of("slot", slot)));
        return jdbc.sql("select id from wellness_checkins where elderly_profile_id = :s and scheduled_for = :at")
                .param("s", seniorId).param("at", java.sql.Timestamp.from(at)).query(UUID.class).single();
    }

    /**
     * A follow-up call requested through an incident (e.g. the family asked us to call again). The caller has
     * already checked permission. Returns the check-in id, or empty if calls aren't allowed right now.
     */
    @Transactional
    public java.util.Optional<UUID> createFollowUpCheckin(UUID seniorId) {
        ElderlyProfile p = seniors.findLive(seniorId).orElseThrow();
        if (p.getStatus() != SeniorStatus.ACTIVE) return java.util.Optional.empty();
        Instant at = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        int hour = at.atZone(ZoneId.of(p.getTimezone())).getHour();
        String slot = hour < 12 ? "MORNING" : hour < 17 ? "AFTERNOON" : "EVENING";
        if (!createCheckin(seniorId, null, slot, at)) return java.util.Optional.empty();
        return java.util.Optional.of(jdbc.sql("select id from wellness_checkins where elderly_profile_id = :s and scheduled_for = :at")
                .param("s", seniorId).param("at", java.sql.Timestamp.from(at)).query(UUID.class).single());
    }

    private boolean jobsEnabled() {
        return jobProps.enabled();
    }

    /** When a senior's call consent is granted, give them the default schedule and plan the next check-ins. */
    @org.springframework.context.event.EventListener
    public void onActivated(com.carecircle.api.care.SeniorActivatedEvent e) {
        ensureDefaults(e.seniorId(), e.byUserId());
        materializeNow();
    }

    private static ScheduleView view(CallSchedule s) {
        return new ScheduleView(s.getId(), s.getSlot(), s.getLocalTime(), List.of(s.getDaysOfWeek()), s.isEnabled(), s.getVersion());
    }
}
