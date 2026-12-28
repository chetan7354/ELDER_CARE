package com.carecircle.api.incidents;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.calls.ScheduleService;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.dispatch.DispatchService;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import com.carecircle.api.incidents.IncidentDtos.*;
import com.carecircle.api.jobs.JobQueue;
import com.carecircle.api.notifications.NotificationService;
import com.carecircle.api.notifications.NotificationService.Message;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Incidents are the record of every situation where someone may need help. Rules:
 * - One unresolved incident per senior per category (database-enforced), so repeated triggers and
 *   concurrent workers add to the same incident instead of creating duplicates.
 * - A possible emergency goes to the care team immediately; it never waits for the family.
 * - A welfare concern (e.g. unreachable) goes to the family first and to the care team if nobody responds in time.
 * - An incident is resolved only with a recorded outcome by a person. An API call succeeding is not an outcome.
 */
@Service
public class IncidentService {
    public static final String JOB_ESCALATE = "INCIDENT_ESCALATE";
    /** Someone pressed the emergency button (see the sos module, which finds the helper). */
    public static final String SOS_BUTTON = "SOS_BUTTON";
    /** Words about suicide or self-harm on a call. Never sends a helper by itself. */
    public static final String UNUSUAL_DISTRESS = "UNUSUAL_DISTRESS";
    private static final Map<String, Integer> RANK = Map.of("LOW", 0, "MEDIUM", 1, "HIGH", 2, "CRITICAL", 3);

    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final AuditService audit;
    private final NotificationService notifications;
    private final ScheduleService schedules;
    private final ElderlyProfileRepository seniors;
    private final JobQueue jobs;
    private final IncidentProperties props;
    private final DispatchService dispatch;
    private final Clock clock;

    public IncidentService(JdbcClient jdbc, AccessPolicy access, AuditService audit, NotificationService notifications,
                           ScheduleService schedules, ElderlyProfileRepository seniors, JobQueue jobs, IncidentProperties props,
                           DispatchService dispatch, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
        this.notifications = notifications;
        this.schedules = schedules;
        this.seniors = seniors;
        this.jobs = jobs;
        this.props = props;
        this.dispatch = dispatch;
        this.clock = clock;
    }

    // ---------- opening ----------

    /**
     * Opens an incident, or adds to the open one of the same category. Runs in the caller's transaction.
     * @return the incident id (new or existing)
     */
    @Transactional
    public UUID open(UUID seniorId, String category, String priority, String source, UUID checkinId, String detail, UUID actorUserId) {
        UUID id = UUID.randomUUID();
        long seq = jdbc.sql("select nextval('incident_ref_seq')").query(Long.class).single();
        int inserted = jdbc.sql("""
                insert into incidents (id, reference, elderly_profile_id, category, priority, trigger_source, checkin_id, detail)
                values (:id, :ref, :s, :cat, :p, :src, :c, :d)
                on conflict (elderly_profile_id, category) where status <> 'RESOLVED' do nothing
                """).param("id", id).param("ref", String.format("INC-%06d", seq)).param("s", seniorId).param("cat", category)
                .param("p", priority).param("src", source).param("c", checkinId).param("d", trim(detail)).update();
        if (inserted == 0) {
            UUID existing = jdbc.sql("""
                    select id from incidents where elderly_profile_id = :s and category = :cat and status <> 'RESOLVED' for update
                    """).param("s", seniorId).param("cat", category).query(UUID.class).single();
            addToExisting(existing, priority, source, detail, actorUserId);
            return existing;
        }
        event(id, actorUserId, "CREATED", label(category) + " (" + priority.toLowerCase() + " priority) from " + source.toLowerCase().replace('_', ' '));
        audit.recordSystem(new Entry(actorUserId, "INCIDENT_OPENED", "incident", id.toString(), seniorId, null,
                Map.of("category", category, "priority", priority, "source", source)));

        ElderlyProfile senior = seniors.findLive(seniorId).orElseThrow();
        int told = notifications.notifyFamily(seniorId, id, familyMessage(category, priority, senior));
        event(id, null, "FAMILY_NOTIFIED", told == 0 ? "No family member is set to receive alerts" : "Alert sent to " + told + " family member(s) in the app"
                + " (email status per person is listed under deliveries)");

        Instant now = clock.instant();
        if ("CRITICAL".equals(priority) || "HIGH".equals(priority) || told == 0) {
            escalateNow(id, "CRITICAL".equals(priority) ? "Possible emergency: care team alerted immediately"
                    : told == 0 ? "Nobody in the family receives alerts, so the care team takes over" : "High priority: care team alerted");
        } else {
            scheduleEscalation(id, now.plus(Duration.ofMinutes(props.familyResponseMinutes())));
        }
        return id;
    }

    private void addToExisting(UUID id, String priority, String source, String detail, UUID actor) {
        Row r = row(id);
        event(id, actor, "TRIGGERED_AGAIN", "Again from " + source.toLowerCase().replace('_', ' ') + (detail == null ? "" : ""));
        if (RANK.get(priority) > RANK.get(r.priority)) {
            jdbc.sql("update incidents set priority = :p, updated_at = now(), version = version + 1 where id = :id")
                    .param("p", priority).param("id", id).update();
            event(id, null, "PRIORITY_RAISED", r.priority + " → " + priority);
        }
        if (detail != null) {
            jdbc.sql("update incidents set detail = left(coalesce(detail || ' | ', '') || :d, 1000) where id = :id")
                    .param("d", detail).param("id", id).update();
        }
        // A second trigger while the family is still handling it means it needs the care team now.
        if ("OPEN".equals(r.status)) escalateNow(id, "Happened again while open");
    }

    // ---------- escalation ----------

    private void scheduleEscalation(UUID id, Instant at) {
        jdbc.sql("update incidents set escalate_at = :at, updated_at = now() where id = :id")
                .param("at", Timestamp.from(at)).param("id", id).update();
        jobs.enqueue(JOB_ESCALATE, Map.of("incidentId", id.toString()), at, "escalate:" + id + ":" + at.getEpochSecond());
    }

    private void escalateNow(UUID id, String why) {
        int n = jdbc.sql("""
                update incidents set status = 'ESCALATED', escalated_at = now(), updated_at = now(), version = version + 1
                where id = :id and status = 'OPEN'
                """).param("id", id).update();
        if (n == 1) {
            event(id, null, "ESCALATED_TO_CARE_TEAM", why);
            if (isUnusualDistress(id)) {
                // Someone who spoke of ending their life needs people they know and trained staff first.
                // A family member or the care team can still ask for a visit.
                event(id, null, "HELPER_NOT_SENT_AUTOMATICALLY",
                        "No helper was asked to visit automatically. Care team to call them now and decide with the family");
                return;
            }
            // Stage 4: ask the nearest verified responder to go and check, in parallel with the care team.
            dispatch.start(id);
        }
    }

    private boolean isUnusualDistress(UUID id) {
        return UNUSUAL_DISTRESS.equals(jdbc.sql("select category from incidents where id = :id").param("id", id)
                .query(String.class).single());
    }

    /** Job body. Idempotent; a postponed deadline makes an older job a no-op. */
    @Transactional
    public void onEscalationDue(UUID id) {
        Optional<Row> r = jdbc.sql("select status, priority, escalate_at from incidents where id = :id for update")
                .param("id", id).query((rs, i) -> new Row(rs.getString(1), rs.getString(2),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant())).optional();
        if (r.isEmpty() || !"OPEN".equals(r.get().status) || r.get().escalateAt == null) return;
        if (r.get().escalateAt.isAfter(clock.instant())) return;
        escalateNow(id, "No family response within " + props.familyResponseMinutes() + " minutes");
    }

    // ---------- family ----------

    @Transactional
    public IncidentDetail familyRespond(User user, UUID id, FamilyResponseRequest req) {
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("Family members only");
        Row r = lockedRow(id);
        UUID seniorId = seniorOf(id);
        access.require(user, seniorId, Capability.VIEW);
        if ("RESOLVED".equals(r.status)) throw ApiException.conflict("ALREADY_RESOLVED", "This alert is already closed");
        jdbc.sql("""
                update incidents set family_response = :a, family_response_by = :u, family_response_at = now(), updated_at = now(),
                       version = version + 1 where id = :id
                """).param("a", req.action()).param("u", user.getId()).param("id", id).update();
        event(id, user.getId(), "FAMILY_" + req.action(), trim(req.note()));
        audit.record(Entry.of(user.getId(), "INCIDENT_FAMILY_RESPONSE", "incident", id, seniorId)
                .withDetails(Map.of("action", req.action())));
        switch (req.action()) {
            case "CONTACTED_SAFE" -> {
                if ("CRITICAL".equals(r.priority)) {
                    event(id, null, "NEEDS_CARE_TEAM_CLOSURE", "Possible emergencies are closed by the care team after they confirm too");
                } else {
                    resolveInternal(id, user.getId(), "SAFE_CONFIRMED_BY_FAMILY",
                            req.note() == null || req.note().isBlank() ? "Family member spoke to them and they are okay" : req.note());
                }
            }
            case "REQUEST_CALL_AGAIN" -> {
                Optional<UUID> c = schedules.createFollowUpCheckin(seniorId);
                event(id, null, c.isPresent() ? "FOLLOW_UP_CALL_STARTED" : "FOLLOW_UP_CALL_NOT_POSSIBLE",
                        c.isPresent() ? "Calling again now" : "Calls are not allowed right now (consent or paused); care team will follow up");
                if (c.isPresent() && "OPEN".equals(r.status)) {
                    scheduleEscalation(id, clock.instant().plus(Duration.ofMinutes(props.familyResponseMinutes())));
                } else {
                    escalateNow(id, "Family asked us to call again but we can't call right now");
                }
            }
            case "REQUEST_VISIT" -> {
                raiseTo(id, r.priority, "HIGH");
                escalateNow(id, "Family asked for someone to visit");
                dispatch.start(id); // no-op if a search or visit is already under way
            }
            case "ESCALATE_EMERGENCY" -> {
                raiseTo(id, r.priority, "CRITICAL");
                escalateNow(id, "Family reported an emergency");
            }
            default -> throw ApiException.badRequest("INVALID_ACTION", "Unknown action");
        }
        return detail(user, id);
    }

    /** "Please send someone to check on them" without an existing alert. */
    @Transactional
    public IncidentDetail familyRequestVisit(User user, UUID seniorId, FamilyVisitRequest req) {
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("Family members only");
        access.require(user, seniorId, Capability.VIEW);
        UUID id = open(seniorId, "FAMILY_REQUESTED_VISIT", "HIGH", "FAMILY", null, req.note(), user.getId());
        return detail(user, id);
    }

    @Transactional
    public List<IncidentSummary> forSenior(User user, UUID seniorId, int days) {
        access.require(user, seniorId, Capability.VIEW);
        return jdbc.sql(SUMMARY + " where i.elderly_profile_id = :s and (i.status <> 'RESOLVED' or i.created_at > now() - make_interval(days => :d)) order by i.created_at desc")
                .param("s", seniorId).param("d", Math.min(Math.max(days, 1), 90)).query(IncidentService::summary).list();
    }

    /** For the emergency-booking module: adds what happened to the alert's timeline. */
    @Transactional
    public void addEvent(UUID incidentId, UUID actor, String type, String note) {
        event(incidentId, actor, type, note);
    }

    // ---------- care team ----------

    @Transactional
    public List<IncidentSummary> openForStaff(User user) {
        requireStaff(user);
        return jdbc.sql(SUMMARY + """
                 where i.status <> 'RESOLVED'
                 order by case i.priority when 'CRITICAL' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2 else 3 end,
                          case i.status when 'ESCALATED' then 0 else 1 end, i.created_at
                """).query(IncidentService::summary).list();
    }

    @Transactional
    public IncidentDetail assignToMe(User user, UUID id) {
        requireStaff(user);
        Row r = lockedRow(id);
        if ("RESOLVED".equals(r.status)) throw ApiException.conflict("ALREADY_RESOLVED", "Already resolved");
        jdbc.sql("update incidents set assigned_to = :u, updated_at = now(), version = version + 1 where id = :id")
                .param("u", user.getId()).param("id", id).update();
        escalateNow(id, "Care team member picked it up");
        event(id, user.getId(), "ASSIGNED", user.getFullName() + " is handling this");
        audit.record(Entry.of(user.getId(), "INCIDENT_ASSIGNED", "incident", id, seniorOf(id)));
        return detail(user, id);
    }

    @Transactional
    public IncidentDetail addNote(User user, UUID id, NoteRequest req) {
        requireStaff(user);
        lockedRow(id);
        event(id, user.getId(), "NOTE", req.note());
        return detail(user, id);
    }

    @Transactional
    public IncidentDetail resolve(User user, UUID id, ResolveRequest req) {
        requireStaff(user);
        Row r = lockedRow(id);
        if ("RESOLVED".equals(r.status)) throw ApiException.conflict("ALREADY_RESOLVED", "Already resolved");
        resolveInternal(id, user.getId(), req.outcome(), req.note());
        audit.record(Entry.of(user.getId(), "INCIDENT_RESOLVED", "incident", id, seniorOf(id)).withDetails(Map.of("outcome", req.outcome())));
        return detail(user, id);
    }

    private void resolveInternal(UUID id, UUID by, String outcome, String note) {
        jdbc.sql("""
                update incidents set status = 'RESOLVED', resolved_at = now(), resolved_by = :u, resolution_outcome = :o,
                       resolution_note = :n, updated_at = now(), version = version + 1 where id = :id and status <> 'RESOLVED'
                """).param("u", by).param("o", outcome).param("n", trim(note)).param("id", id).update();
        event(id, by, "RESOLVED", label(outcome) + (note == null ? "" : ": " + note));
        dispatch.onIncidentResolved(id);
    }

    // ---------- read ----------

    @Transactional
    public IncidentDetail detail(User user, UUID id) {
        UUID seniorId = seniorOf(id);
        AccessPolicy.Access a = access.require(user, seniorId, Capability.VIEW);
        boolean health = a.isStaff() ? user.hasPermission(StaffPermission.HEALTH_DATA)
                : a.relationship().map(rel -> rel.canViewHealth()).orElse(false);
        IncidentSummary s = jdbc.sql(SUMMARY + " where i.id = :id").param("id", id).query(IncidentService::summary).single();
        record Extra(String detail, String note) {}
        Extra x = jdbc.sql("select detail, resolution_note from incidents where id = :id").param("id", id)
                .query((rs, i) -> new Extra(rs.getString(1), rs.getString(2))).single();
        List<EventView> timeline = jdbc.sql("""
                select e.at, coalesce(u.full_name, 'System'), e.type, e.note from incident_events e left join users u on u.id = e.actor_user_id
                where e.incident_id = :id order by e.at, e.id
                """).param("id", id).query((rs, i) -> new EventView(rs.getTimestamp(1).toInstant(), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        ElderlyProfile p = a.senior();
        String dispatchStatus = jdbc.sql("select dispatch_status from incidents where id = :id").param("id", id).query(String.class).single();
        return new IncidentDetail(s, health ? x.detail() : null, !health && x.detail() != null, x.note(), timeline,
                notifications.deliveries(id), p.getCity(), p.getPhoneE164(), dispatchStatus, dispatch.offersFor(id, a.isStaff()));
    }

    // ---------- helpers ----------

    private static final String SUMMARY = """
            select i.id, i.reference, i.elderly_profile_id, p.full_name, i.category, i.priority, i.status, i.trigger_source,
                   i.created_at, i.escalate_at, i.escalated_at, i.family_response, i.family_response_at, u.full_name as assignee,
                   i.resolved_at, i.resolution_outcome
            from incidents i join elderly_profiles p on p.id = i.elderly_profile_id left join users u on u.id = i.assigned_to
            """;

    private static IncidentSummary summary(ResultSet rs, int i) throws SQLException {
        return new IncidentSummary(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), ts(rs, 9), ts(rs, 10), ts(rs, 11),
                rs.getString(12), ts(rs, 13), rs.getString(14), ts(rs, 15), rs.getString(16));
    }

    private static Instant ts(ResultSet rs, int i) throws SQLException {
        Timestamp t = rs.getTimestamp(i);
        return t == null ? null : t.toInstant();
    }

    private record Row(String status, String priority, Instant escalateAt) {}

    private Row row(UUID id) {
        return jdbc.sql("select status, priority, escalate_at from incidents where id = :id").param("id", id)
                .query((rs, i) -> new Row(rs.getString(1), rs.getString(2), ts(rs, 3))).optional()
                .orElseThrow(() -> ApiException.notFound("Incident"));
    }

    private Row lockedRow(UUID id) {
        return jdbc.sql("select status, priority, escalate_at from incidents where id = :id for update").param("id", id)
                .query((rs, i) -> new Row(rs.getString(1), rs.getString(2), ts(rs, 3))).optional()
                .orElseThrow(() -> ApiException.notFound("Incident"));
    }

    private UUID seniorOf(UUID id) {
        return jdbc.sql("select elderly_profile_id from incidents where id = :id").param("id", id).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Incident"));
    }

    private void raiseTo(UUID id, String current, String target) {
        if (RANK.get(target) > RANK.get(current)) {
            jdbc.sql("update incidents set priority = :p, updated_at = now() where id = :id").param("p", target).param("id", id).update();
            event(id, null, "PRIORITY_RAISED", current + " → " + target);
        }
    }

    private void event(UUID incident, UUID actor, String type, String note) {
        jdbc.sql("""
                insert into incident_events (id, incident_id, at, actor_type, actor_user_id, type, note)
                values (:id, :i, clock_timestamp(), :t, :u, :type, :n)
                """).param("id", UUID.randomUUID()).param("i", incident).param("t", actor == null ? "SYSTEM" : "USER")
                .param("u", actor).param("type", type).param("n", trim(note)).update();
    }

    private static void requireStaff(User user) {
        if (!user.getRole().isStaff()) throw ApiException.forbidden("Care team only");
    }

    private static String trim(String s) {
        if (s == null || s.isBlank()) return null;
        return s.length() > 1000 ? s.substring(0, 1000) : s.trim();
    }

    static String label(String code) {
        String s = code.toLowerCase().replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Family alert text. Deliberately no health details: it may be read on a lock screen or in a shared inbox. */
    private Message familyMessage(String category, String priority, ElderlyProfile p) {
        String name = p.getPreferredName() + (p.getHonorific() == null ? "" : " " + p.getHonorific());
        return switch (category) {
            case "REPEATED_UNANSWERED" -> new Message("WELFARE_UNREACHABLE",
                    "Important: we couldn't reach " + name,
                    "We were unable to complete today's check-in call with " + name + " after several tries. "
                            + "Please try calling them, then open CareCircle and tell us what you found, or ask us to call again or send someone. "
                            + "If nobody responds in " + props.familyResponseMinutes() + " minutes, our care team will follow up.");
            case "FAMILY_REQUESTED_VISIT" -> new Message("VISIT_REQUESTED",
                    "A visit was requested for " + name,
                    "A family member asked for someone to check on " + name + ". Our care team has been alerted and will update you in CareCircle.");
            case "EXPLICIT_HELP_REQUEST" -> "CRITICAL".equals(priority)
                    ? urgent(name)
                    : new Message("HELP_REQUESTED", name + " asked for help",
                            "During today's check-in call " + name + " asked for some help. Our care team will follow up; you can see the details in CareCircle.");
            case SOS_BUTTON -> new Message("SOS_STARTED", "EMERGENCY: " + name + " needs help now",
                    "The emergency button was pressed for " + name + ". We are asking nearby helpers and hospitals to come. "
                            + "Please call " + name + " now and open CareCircle to follow it live. For an ambulance call 112 or 108.");
            default -> urgent(name);
        };
    }

    private static Message urgent(String name) {
        return new Message("POSSIBLE_EMERGENCY", "Urgent: " + name + " may need help now",
                "During today's check-in call " + name + " said something that may mean they need help. Our care team has been alerted. "
                        + "Please call them now. If you think it is a medical emergency, call 112.");
    }
}
