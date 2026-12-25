package com.carecircle.api.dashboard;

import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The family's "how are they today" view. Every status is derived from positive, timestamped evidence.
 * No evidence today means "not yet contacted", never "safe". "Confirmed safe" needs a person to have confirmed it.
 */
@Service
public class FamilyDashboardService {
    private final JdbcClient jdbc;
    private final Clock clock;

    public FamilyDashboardService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Safety(String code, String text, Instant at) {}
    public record Medicines(int confirmed, int answered, int due) {}
    public record TimelineItem(Instant at, String kind, String text) {}
    public record SeniorToday(UUID seniorId, String name, String accountStatus, Safety safety, int checkinsCompleted,
                              int checkinsRemaining, Medicines medicines, int activeAlerts, Instant lastInteractionAt,
                              Instant nextCheckinAt, List<TimelineItem> timeline) {}

    private record Rel(UUID seniorId, String name, String status, String tz, boolean health) {}

    @Transactional(readOnly = true)
    public List<SeniorToday> forFamily(User user) {
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("Family members only");
        List<Rel> rels = jdbc.sql("""
                select p.id, p.preferred_name || coalesce(' ' || p.honorific, ''), p.status, p.timezone, r.can_view_health
                from family_relationships r join elderly_profiles p on p.id = r.elderly_profile_id
                where r.user_id = :u and r.status = 'ACTIVE' and p.deleted_at is null order by p.created_at
                """).param("u", user.getId())
                .query((rs, i) -> new Rel(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5)))
                .list();
        return rels.stream().map(this::today).toList();
    }

    private record Checkin(Instant scheduledFor, String state, Instant changedAt) {}
    private record Incident(String category, String priority, String status, Instant createdAt, Instant resolvedAt, String outcome) {}

    private SeniorToday today(Rel r) {
        ZoneId zone = ZoneId.of(r.tz());
        Instant now = clock.instant();
        LocalDate day = LocalDate.ofInstant(now, zone);
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();

        List<Checkin> checkins = jdbc.sql("""
                select scheduled_for, state, state_changed_at from wellness_checkins
                where elderly_profile_id = :s and scheduled_for >= :a and scheduled_for < :b order by scheduled_for
                """).param("s", r.seniorId()).param("a", Timestamp.from(start)).param("b", Timestamp.from(end))
                .query((rs, i) -> new Checkin(rs.getTimestamp(1).toInstant(), rs.getString(2), rs.getTimestamp(3).toInstant())).list();
        List<Incident> incidents = jdbc.sql("""
                select category, priority, status, created_at, resolved_at, resolution_outcome from incidents
                where elderly_profile_id = :s and (status <> 'RESOLVED' or resolved_at >= :a) order by created_at
                """).param("s", r.seniorId()).param("a", Timestamp.from(start))
                .query((rs, i) -> new Incident(rs.getString(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(), rs.getString(6))).list();

        List<Incident> open = incidents.stream().filter(i -> !"RESOLVED".equals(i.status())).toList();
        Checkin lastDone = checkins.stream().filter(c -> c.state().startsWith("COMPLETED"))
                .max(Comparator.comparing(Checkin::changedAt)).orElse(null);
        Checkin lastFinished = checkins.stream().filter(c -> isFinished(c.state()))
                .max(Comparator.comparing(Checkin::changedAt)).orElse(null);
        Incident confirmed = incidents.stream().filter(i -> i.outcome() != null && i.outcome().startsWith("SAFE_CONFIRMED"))
                .max(Comparator.comparing(Incident::resolvedAt)).orElse(null);

        Safety safety;
        // An emergency comes first even when calls aren't running: the emergency button works without them.
        if (open.stream().anyMatch(i -> "CRITICAL".equals(i.priority()))) {
            safety = new Safety("EMERGENCY_IN_PROGRESS", "Possible emergency: our care team is handling it",
                    open.stream().filter(i -> "CRITICAL".equals(i.priority())).findFirst().get().createdAt());
        } else if (!"ACTIVE".equals(r.status())) {
            safety = new Safety("NOT_ACTIVE", "PENDING_CONSENT".equals(r.status())
                    ? "Check-ins haven't started: waiting for their consent" : "Check-in calls are paused", null);
        } else if (open.stream().anyMatch(i -> !"REPEATED_UNANSWERED".equals(i.category()))) {
            safety = new Safety("HUMAN_ASSISTANCE_REQUESTED", "Help has been requested: our care team is following up",
                    open.stream().filter(i -> !"REPEATED_UNANSWERED".equals(i.category())).findFirst().get().createdAt());
        } else if (!open.isEmpty() || (lastFinished != null && "UNREACHABLE".equals(lastFinished.state())
                && (confirmed == null || confirmed.resolvedAt().isBefore(lastFinished.changedAt())))) {
            safety = new Safety("UNABLE_TO_VERIFY", "We couldn't reach them on the last check-in",
                    lastFinished != null ? lastFinished.changedAt() : open.get(0).createdAt());
        } else if (confirmed != null && (lastDone == null || confirmed.resolvedAt().isAfter(lastDone.changedAt()))) {
            safety = new Safety("CONFIRMED_SAFE", "SAFE_CONFIRMED_BY_FAMILY".equals(confirmed.outcome())
                    ? "A family member confirmed they're okay" : "Our care team confirmed they're okay", confirmed.resolvedAt());
        } else if (lastDone != null) {
            safety = new Safety("CHECKIN_COMPLETED", "COMPLETED_WITH_CONCERN".equals(lastDone.state())
                    ? "Spoke with them; something needs follow-up" : "Spoke with them on today's check-in", lastDone.changedAt());
        } else {
            safety = new Safety("NOT_YET_CONTACTED", "Not spoken with them yet today", null);
        }

        int completed = (int) checkins.stream().filter(c -> c.state().startsWith("COMPLETED")).count();
        int remaining = (int) checkins.stream().filter(c -> !isFinished(c.state())).count();
        Instant next = checkins.stream().filter(c -> "SCHEDULED".equals(c.state()) && c.scheduledFor().isAfter(now))
                .map(Checkin::scheduledFor).min(Comparator.naturalOrder()).orElse(null);

        Medicines meds = null;
        if (r.health()) {
            int due = jdbc.sql("""
                    select coalesce(sum(cardinality(slots)), 0) from medications where elderly_profile_id = :s and deleted_at is null
                      and status = 'ACTIVE' and start_date <= :d and (end_date is null or end_date >= :d)
                    """).param("s", r.seniorId()).param("d", day).query(Integer.class).single();
            record Count(int confirmed, int answered) {}
            Count c = jdbc.sql("""
                    select count(*) filter (where status = 'TAKEN_CONFIRMED'), count(*) filter (where status <> 'UNABLE_TO_CONFIRM')
                    from medication_logs where elderly_profile_id = :s and dose_date = :d
                    """).param("s", r.seniorId()).param("d", day).query((rs, i) -> new Count(rs.getInt(1), rs.getInt(2))).single();
            meds = new Medicines(c.confirmed(), c.answered(), due);
        }

        List<TimelineItem> timeline = new ArrayList<>();
        for (Checkin c : checkins) {
            if (isFinished(c.state()) || "RETRY_WAIT".equals(c.state())) timeline.add(new TimelineItem(c.changedAt(), "CHECKIN", checkinText(c.state())));
        }
        for (Incident i : incidents) {
            if (!i.createdAt().isBefore(start)) timeline.add(new TimelineItem(i.createdAt(), "ALERT", "Alert raised: " + pretty(i.category())));
            if (i.resolvedAt() != null) timeline.add(new TimelineItem(i.resolvedAt(), "ALERT", "Alert closed: " + pretty(i.outcome())));
        }
        if (r.health()) {
            jdbc.sql("""
                    select l.recorded_at, m.name, l.status from medication_logs l join medications m on m.id = l.medication_id
                    where l.elderly_profile_id = :s and l.dose_date = :d
                    """).param("s", r.seniorId()).param("d", day)
                    .query((rs, i) -> new TimelineItem(rs.getTimestamp(1).toInstant(), "MEDICINE", rs.getString(2) + ": " + medText(rs.getString(3))))
                    .list().forEach(timeline::add);
        }
        timeline.sort(Comparator.comparing(TimelineItem::at));
        Instant lastInteraction = lastDone == null ? null : lastDone.changedAt();

        return new SeniorToday(r.seniorId(), r.name(), r.status(), safety, completed, remaining, meds, open.size(), lastInteraction, next, timeline);
    }

    private static boolean isFinished(String s) {
        return s.startsWith("COMPLETED") || s.equals("UNREACHABLE") || s.equals("EMERGENCY_FLAGGED") || s.startsWith("SKIPPED");
    }

    private static String checkinText(String s) {
        return switch (s) {
            case "COMPLETED" -> "Check-in call completed";
            case "COMPLETED_WITH_CONCERN" -> "Check-in call completed, needs follow-up";
            case "UNREACHABLE" -> "Couldn't reach them for the check-in";
            case "EMERGENCY_FLAGGED" -> "Possible emergency on the check-in call";
            case "RETRY_WAIT" -> "No answer yet, trying again";
            default -> "Check-in not made (" + pretty(s) + ")";
        };
    }

    private static String medText(String s) {
        return switch (s) {
            case "TAKEN_CONFIRMED" -> "taken (confirmed)";
            case "NOT_TAKEN" -> "not taken";
            case "UNSURE" -> "not sure";
            case "SKIPPED_PER_DOCTOR" -> "skipped, doctor's instruction (as reported)";
            default -> "couldn't confirm";
        };
    }

    private static String pretty(String code) {
        if (code == null) return "";
        String s = code.toLowerCase().replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
