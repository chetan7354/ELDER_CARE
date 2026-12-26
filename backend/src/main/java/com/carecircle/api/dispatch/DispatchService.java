package com.carecircle.api.dispatch;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.consent.ConsentPurpose;
import com.carecircle.api.consent.ConsentService;
import com.carecircle.api.dispatch.DispatchDtos.*;
import com.carecircle.api.dispatch.NearestSelector.Candidate;
import com.carecircle.api.identity.User;
import com.carecircle.api.jobs.JobQueue;
import com.carecircle.api.notifications.NotificationService;
import com.carecircle.api.notifications.NotificationService.Message;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nearest-responder dispatch: when nobody can confirm a senior is okay, ask the closest verified,
 * on-duty responder to go and check, and keep asking the next closest until someone accepts.
 *
 * <pre>
 *  escalated ──► consent + home location? ──no──► care team arranges it (NOT_ALLOWED / NO_LOCATION)
 *                    │ yes
 *                    ▼
 *   wave n: geohash cells → candidates → haversine filter → k nearest (heap) ──none──► NO_RESPONDER → care team
 *                    │ offers sent, timer set (durable job)
 *        ┌───────────┼──────────────┐
 *     accept      decline        timer fires
 *   (first wins)  (all declined)  (no answer)
 *        │           └──────┬───────┘
 *        ▼                  ▼
 *    ASSIGNED ─► arrived ─► outcome      wave n+1 (people already asked are skipped; stops after maxWaves)
 * </pre>
 *
 * Concurrency: every state change locks the incident row first ({@code select … for update}), so
 * accepts, declines and timers for one incident run one at a time; two database unique indexes
 * (one live visit per incident, one per responder) back this up even if a code path forgot the lock.
 * Timers are rows in the durable job table, so a restart or a second server never loses or doubles one.
 */
@Service
public class DispatchService {
    public static final String JOB_EXPIRE = "DISPATCH_OFFER_EXPIRE";
    public static final String JOB_ARRIVAL_CHECK = "DISPATCH_ARRIVAL_CHECK";
    private static final Set<String> RESTARTABLE = Set.of("NOT_STARTED", "NOT_ALLOWED", "NO_LOCATION", "NO_RESPONDER", "ADDRESS_PROBLEM");

    private final JdbcClient jdbc;
    private final ConsentService consent;
    private final NotificationService notifications;
    private final JobQueue jobs;
    private final AuditService audit;
    private final ResponderService responders;
    private final DispatchProperties props;
    private final Clock clock;

    public DispatchService(JdbcClient jdbc, ConsentService consent, NotificationService notifications, JobQueue jobs,
                           AuditService audit, ResponderService responders, DispatchProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.consent = consent;
        this.notifications = notifications;
        this.jobs = jobs;
        this.audit = audit;
        this.responders = responders;
        this.props = props;
        this.clock = clock;
    }

    // =====================================================================================
    // Starting and waves
    // =====================================================================================

    /** Starts dispatch for an incident. Idempotent: does nothing while a search or visit is already under way. */
    @Transactional
    public void start(UUID incidentId) {
        Inc inc = lockIncident(incidentId);
        if ("RESOLVED".equals(inc.status) || !RESTARTABLE.contains(inc.dispatchStatus)) return;
        // A pressed emergency button runs its own, faster search (sos module). Don't send a second person.
        if (jdbc.sql("select category = 'SOS_BUTTON' from incidents where id = :id").param("id", incidentId).query(Boolean.class).single()) return;
        if (!consent.isGranted(inc.seniorId, ConsentPurpose.RESPONDER_VISITS)) {
            setDispatch(incidentId, "NOT_ALLOWED", null);
            event(incidentId, null, "DISPATCH_NOT_ALLOWED",
                    "No responder sent: the senior has not agreed to home visits. Care team to contact family or neighbours");
            return;
        }
        if (inc.lat == null) {
            setDispatch(incidentId, "NO_LOCATION", null);
            event(incidentId, null, "DISPATCH_NO_LOCATION",
                    "No responder sent: the home location is not set on the profile. Care team to arrange a visit");
            return;
        }
        jdbc.sql("update incidents set dispatch_wave = 0, updated_at = now() where id = :id").param("id", incidentId).update();
        nextWave(incidentId);
    }

    /** Care team: search again after "no responder" or an address problem. People already asked are skipped. */
    @Transactional
    public void retry(User staff, UUID incidentId) {
        requireStaff(staff);
        Inc inc = lockIncident(incidentId);
        if (!RESTARTABLE.contains(inc.dispatchStatus)) {
            throw ApiException.conflict("DISPATCH_ACTIVE", "A responder search or visit is already under way");
        }
        event(incidentId, staff.getId(), "DISPATCH_RETRY", "Care team started a new responder search");
        setDispatch(incidentId, "NOT_STARTED", null);
        start(incidentId);
    }

    /** One wave: find the nearest eligible responders not asked before, offer, and set the timer. Caller holds the incident lock. */
    private void nextWave(UUID incidentId) {
        Inc inc = lockIncident(incidentId);
        if ("RESOLVED".equals(inc.status) || hasLiveVisit(incidentId)) return;
        int wave = inc.wave + 1;
        if (wave > props.maxWaves()) {
            setDispatch(incidentId, "NO_RESPONDER", null);
            event(incidentId, null, "DISPATCH_EXHAUSTED", "No responder accepted after " + props.maxWaves()
                    + " rounds of requests. Care team must arrange a visit now");
            return;
        }
        boolean critical = "CRITICAL".equals(inc.priority);
        int k = critical ? props.criticalWaveSize() : props.waveSize();
        List<Candidate> picked = NearestSelector.nearest(candidates(incidentId, inc.lat, inc.lng), k);
        if (picked.isEmpty()) {
            setDispatch(incidentId, "NO_RESPONDER", wave);
            event(incidentId, null, "DISPATCH_NO_RESPONDER", (wave == 1 ? "No" : "No more") + " verified, on-duty responders within "
                    + km(props.maxRadiusKm() * 1000) + ". Care team must arrange a visit now");
            return;
        }
        Instant now = clock.instant();
        Instant expires = now.plusSeconds(critical ? props.criticalOfferTimeoutSeconds() : props.offerTimeoutSeconds());
        int rank = 0;
        List<String> names = new ArrayList<>();
        for (Candidate c : picked) {
            rank++;
            UUID offerId = UUID.randomUUID();
            jdbc.sql("""
                    insert into responder_assignments (id, incident_id, responder_id, wave, rank, distance_m, status, offered_at, expires_at)
                    values (:id, :i, :r, :w, :rank, :d, 'OFFERED', :at, :exp)
                    """).param("id", offerId).param("i", incidentId).param("r", c.responderId()).param("w", wave).param("rank", rank)
                    .param("d", c.distanceMeters()).param("at", Timestamp.from(now)).param("exp", Timestamp.from(expires)).update();
            names.add(shortName(c.name()) + " (" + km(c.distanceMeters()) + " away)");
            notifications.notifyUser(userOf(c.responderId()), inc.seniorId, incidentId, new Message("VISIT_OFFER",
                    critical ? "Urgent welfare visit request near you" : "Welfare visit request near you",
                    "Someone about " + km(c.distanceMeters()) + " from you needs a check-in visit. Open CareCircle to accept or decline within "
                            + Duration.between(now, expires).toMinutes() + " min."));
        }
        jdbc.sql("update incidents set dispatch_status = 'OFFERED', dispatch_wave = :w, updated_at = now() where id = :id")
                .param("w", wave).param("id", incidentId).update();
        event(incidentId, null, "DISPATCH_OFFERED", "Round " + wave + ": asked " + String.join(", ", names)
                + ". Waiting " + Duration.between(now, expires).toSeconds() / 60.0 + " min for an answer (straight-line distance, approx.)");
        jobs.enqueue(JOB_EXPIRE, Map.of("incidentId", incidentId.toString(), "wave", wave), expires,
                "dispatch-expire:" + incidentId + ":" + wave);
    }

    /**
     * Retrieval in two steps. (1) Index: responders whose geohash prefix is one of the 9 cells around the
     * home, so only nearby rows are read. (2) Exact: haversine distance within both the policy maximum
     * and the responder's own radius. Location must be fresh; people on another visit or already asked
     * for this incident are skipped.
     */
    private List<Candidate> candidates(UUID incidentId, double lat, double lng) {
        Geo.Cover cover = Geo.cover(lat, lng, props.maxRadiusKm());
        // Indexed precisions are 3..6. Truncating a finer cell to 6 characters gives its parent cell, a
        // superset, so the search stays complete. (Radius is capped at 25 km, so precision is never below 3.)
        int p = Math.max(3, Math.min(6, cover.precision()));
        List<String> cells = cover.cells().stream().map(c -> c.substring(0, Math.min(p, c.length()))).distinct().toList();
        Instant now = clock.instant();
        Instant freshAfter = now.minus(Duration.ofHours(props.locationMaxAgeHours()));
        // p is an int we chose (3..6), never user input; it must be a literal for the partial index to match.
        String sql = """
                select r.id, u.full_name, r.latitude, r.longitude, r.service_radius_km, r.location_updated_at
                from responders r join users u on u.id = r.user_id
                where r.verification_status = 'VERIFIED' and r.available and u.status = 'ACTIVE' and r.kind = 'PERSON'
                  and left(r.geohash, %d) in (:cells)
                  and r.location_updated_at > :fresh
                  and not exists (select 1 from responder_assignments a where a.responder_id = r.id and a.status in ('ACCEPTED','ARRIVED'))
                  and not exists (select 1 from sos_offers o where o.responder_id = r.id and o.status in ('ACCEPTED','ARRIVED','TO_HOSPITAL'))
                  and not exists (select 1 from responder_assignments a where a.responder_id = r.id and a.incident_id = :inc)
                """.formatted(p);
        List<String> queryCells = cells;
        List<Candidate> out = new ArrayList<>();
        double maxM = props.maxRadiusKm() * 1000;
        jdbc.sql(sql).param("cells", queryCells).param("fresh", Timestamp.from(freshAfter)).param("inc", incidentId)
                .query((rs, i) -> {
                    double d = Geo.distanceMeters(lat, lng, rs.getBigDecimal(3).doubleValue(), rs.getBigDecimal(4).doubleValue());
                    double own = rs.getBigDecimal(5).doubleValue() * 1000;
                    if (d <= Math.min(maxM, own)) {
                        long age = Duration.between(rs.getTimestamp(6).toInstant(), now).toSeconds();
                        out.add(new Candidate(rs.getObject(1, UUID.class), rs.getString(2), (int) Math.round(d), Math.max(0, age)));
                    }
                    return null;
                }).list();
        return out;
    }

    /** Timer job. Idempotent: an older wave's timer, or one after someone accepted, does nothing. */
    @Transactional
    public void onOffersExpired(UUID incidentId, int wave) {
        Inc inc = lockIncident(incidentId);
        if ("RESOLVED".equals(inc.status) || inc.wave != wave) return;
        Instant now = clock.instant();
        List<String> expired = jdbc.sql("""
                update responder_assignments a set status = 'EXPIRED', responded_at = :now, version = a.version + 1
                from responders r join users u on u.id = r.user_id
                where a.responder_id = r.id and a.incident_id = :i and a.wave = :w and a.status = 'OFFERED' and a.expires_at <= :now
                returning u.full_name
                """).param("now", Timestamp.from(now)).param("i", incidentId).param("w", wave).query(String.class).list();
        if (!expired.isEmpty()) {
            event(incidentId, null, "DISPATCH_NO_ANSWER", "No answer in time from " + String.join(", ", expired.stream().map(DispatchService::shortName).toList()));
        }
        if (!hasLiveVisit(incidentId) && !hasOpenOffers(incidentId)) nextWave(incidentId);
    }

    // =====================================================================================
    // Responder actions
    // =====================================================================================

    @Transactional(readOnly = true)
    public List<VisitView> myVisits(User user) {
        ResponderService.Self me = responders.requireResponder(user);
        List<UUID> ids = jdbc.sql("""
                select id from responder_assignments where responder_id = :r
                  and (status in ('OFFERED','ACCEPTED','ARRIVED') or offered_at > now() - interval '7 days')
                order by case status when 'ARRIVED' then 0 when 'ACCEPTED' then 1 when 'OFFERED' then 2 else 3 end, offered_at desc
                limit 30
                """).param("r", me.id()).query(UUID.class).list();
        return ids.stream().map(this::visitView).toList();
    }

    /** First accept wins. Locks the incident so two accepts for it run one after the other. */
    @Transactional
    public VisitView accept(User user, UUID offerId) {
        ResponderService.Self me = responders.requireResponder(user);
        if (!"VERIFIED".equals(me.status())) throw ApiException.forbidden("Only verified responders can accept visits");
        Offer o = offer(offerId, me.id());
        Inc inc = lockIncident(o.incidentId);
        Offer cur = offer(offerId, me.id());
        if ("RESOLVED".equals(inc.status)) throw ApiException.conflict("NO_LONGER_NEEDED", "This visit is no longer needed");
        if (!"OFFERED".equals(cur.status)) {
            throw ApiException.conflict("OFFER_CLOSED", switch (cur.status) {
                case "CANCELLED" -> "Someone else already accepted this visit";
                case "EXPIRED" -> "This request timed out and was offered to someone else";
                default -> "This request is no longer open";
            });
        }
        if (!cur.expiresAt.isAfter(clock.instant())) throw ApiException.conflict("OFFER_CLOSED", "This request timed out and was offered to someone else");
        if (hasLiveVisit(o.incidentId)) throw ApiException.conflict("OFFER_CLOSED", "Someone else already accepted this visit");
        if (responders.lockAndCheckBusy(me.id())) {
            throw ApiException.conflict("ALREADY_ON_A_VISIT", "Finish your current visit before accepting another");
        }
        try {
            int n = jdbc.sql("update responder_assignments set status = 'ACCEPTED', responded_at = :now, version = version + 1 where id = :id and status = 'OFFERED'")
                    .param("now", Timestamp.from(clock.instant())).param("id", offerId).update();
            if (n == 0) throw ApiException.conflict("OFFER_CLOSED", "This request is no longer open"); // their account was closed meanwhile
        } catch (DuplicateKeyException e) {
            // ra_one_live_visit_per_responder: they are already on another visit.
            throw ApiException.conflict("ALREADY_ON_A_VISIT", "Finish your current visit before accepting another");
        }
        jdbc.sql("""
                update responder_assignments set status = 'CANCELLED', responded_at = now(), reason = 'Another responder accepted',
                       version = version + 1 where incident_id = :i and status = 'OFFERED'
                """).param("i", o.incidentId).update();
        setDispatch(o.incidentId, "ASSIGNED", null);
        int eta = props.etaMinutes(cur.distanceM);
        String name = user.getFullName();
        event(o.incidentId, user.getId(), "RESPONDER_ACCEPTED", shortName(name) + " accepted and is on the way ("
                + km(cur.distanceM) + ", about " + eta + " min, estimate)");
        notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("RESPONDER_ON_THE_WAY", offerId),
                "A verified responder is on the way",
                shortName(name) + ", a CareCircle-verified responder (welfare visit, not medical help), accepted and should reach in about "
                        + eta + " minutes (estimate). We will tell you what they find."));
        audit.record(Entry.of(user.getId(), "DISPATCH_ACCEPTED", "responder_assignment", offerId, inc.seniorId));
        jobs.enqueue(JOB_ARRIVAL_CHECK, Map.of("offerId", offerId.toString()),
                clock.instant().plus(Duration.ofMinutes(eta + props.arrivalGraceMinutes())), "dispatch-arrival:" + offerId);
        return visitView(offerId);
    }

    @Transactional
    public VisitView decline(User user, UUID offerId, DeclineRequest req) {
        ResponderService.Self me = responders.requireResponder(user);
        Offer o = offer(offerId, me.id());
        lockIncident(o.incidentId);
        int n = jdbc.sql("""
                update responder_assignments set status = 'DECLINED', responded_at = now(), reason = :r, version = version + 1
                where id = :id and status = 'OFFERED'
                """).param("r", blankToNull(req.reason())).param("id", offerId).update();
        if (n == 0) throw ApiException.conflict("OFFER_CLOSED", "This request is no longer open");
        event(o.incidentId, user.getId(), "RESPONDER_DECLINED", shortName(user.getFullName()) + " can't go"
                + (blankToNull(req.reason()) == null ? "" : ": " + req.reason().trim()));
        // Don't make the senior wait for the timer when everyone in this round has said no.
        if (!hasLiveVisit(o.incidentId) && !hasOpenOffers(o.incidentId)) nextWave(o.incidentId);
        return visitView(offerId);
    }

    /** After accepting: "I can't make it after all." The search continues with the next nearest. */
    @Transactional
    public VisitView withdraw(User user, UUID offerId, DeclineRequest req) {
        ResponderService.Self me = responders.requireResponder(user);
        Offer o = offer(offerId, me.id());
        lockIncident(o.incidentId);
        int n = jdbc.sql("""
                update responder_assignments set status = 'WITHDRAWN', reason = :r, version = version + 1
                where id = :id and status = 'ACCEPTED'
                """).param("r", blankToNull(req.reason())).param("id", offerId).update();
        if (n == 0) throw ApiException.conflict("NOT_ACCEPTED", "You can only withdraw from a visit you accepted and haven't reached yet");
        event(o.incidentId, user.getId(), "RESPONDER_WITHDREW", shortName(user.getFullName()) + " can no longer go"
                + (blankToNull(req.reason()) == null ? "" : ": " + req.reason().trim()) + ". Asking the next nearest responder");
        setDispatch(o.incidentId, "SEARCHING", null);
        nextWave(o.incidentId);
        return visitView(offerId);
    }

    @Transactional
    public VisitView arrive(User user, UUID offerId) {
        ResponderService.Self me = responders.requireResponder(user);
        Offer o = offer(offerId, me.id());
        Inc inc = lockIncident(o.incidentId);
        int n = jdbc.sql("""
                update responder_assignments set status = 'ARRIVED', arrived_at = :now, version = version + 1
                where id = :id and status = 'ACCEPTED'
                """).param("now", Timestamp.from(clock.instant())).param("id", offerId).update();
        if (n == 0) throw ApiException.conflict("NOT_ACCEPTED", "Accept the visit first");
        setDispatch(o.incidentId, "ON_SITE", null);
        event(o.incidentId, user.getId(), "RESPONDER_ARRIVED", shortName(user.getFullName()) + " has reached the address");
        notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("RESPONDER_ARRIVED", offerId), "The responder has arrived",
                shortName(user.getFullName()) + " has reached the address and is checking now."));
        return visitView(offerId);
    }

    /**
     * The real-world result. Only this closes the loop: an accepted request is not a completed visit.
     * Safe and well resolves a non-emergency incident; everything else keeps it open for the care team.
     */
    @Transactional
    public VisitView complete(User user, UUID offerId, CompleteRequest req) {
        ResponderService.Self me = responders.requireResponder(user);
        Offer o = offer(offerId, me.id());
        Inc inc = lockIncident(o.incidentId);
        String note = blankToNull(req.note());
        if (!"SAFE_AND_WELL".equals(req.outcome()) && note == null) {
            throw ApiException.badRequest("NOTE_REQUIRED", "Please describe what you found");
        }
        int n = jdbc.sql("""
                update responder_assignments set status = 'COMPLETED', completed_at = :now, outcome = :o, outcome_note = :n,
                       version = version + 1 where id = :id and status = 'ARRIVED'
                """).param("now", Timestamp.from(clock.instant())).param("o", req.outcome()).param("n", note).param("id", offerId).update();
        if (n == 0) throw ApiException.conflict("NOT_ARRIVED", "Mark that you have arrived first");
        String who = shortName(user.getFullName());
        audit.record(Entry.of(user.getId(), "DISPATCH_VISIT_COMPLETED", "responder_assignment", offerId, inc.seniorId)
                .withDetails(Map.of("outcome", req.outcome())));
        switch (req.outcome()) {
            case "SAFE_AND_WELL" -> {
                setDispatch(o.incidentId, "DONE", null);
                event(o.incidentId, user.getId(), "VISIT_SAFE_AND_WELL", who + " saw them in person: safe and well" + (note == null ? "" : ". " + note));
                notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("VISIT_OUTCOME", offerId), "Good news: they are okay",
                        who + " visited in person and found them safe and well."));
                if ("CRITICAL".equals(inc.priority)) {
                    event(o.incidentId, null, "NEEDS_CARE_TEAM_CLOSURE", "Possible emergencies are closed by the care team after they confirm too");
                } else {
                    resolve(o.incidentId, user.getId(), "SAFE_CONFIRMED_BY_RESPONDER", "Visited by " + who + ": safe and well");
                }
            }
            case "NEEDS_HELP" -> {
                setDispatch(o.incidentId, "DONE", null);
                raise(o.incidentId, inc.priority, "HIGH");
                event(o.incidentId, user.getId(), "VISIT_NEEDS_HELP", who + " found they need help: " + note + ". Care team to act now");
                notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("VISIT_OUTCOME", offerId), "They need some help",
                        who + " visited and found they need some help. Our care team will call you now. If it is a medical emergency, call 112."));
            }
            case "EMERGENCY_SERVICES_CALLED" -> {
                setDispatch(o.incidentId, "DONE", null);
                raise(o.incidentId, inc.priority, "CRITICAL");
                event(o.incidentId, user.getId(), "VISIT_EMERGENCY_SERVICES", who + " called emergency services: " + note);
                notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("VISIT_OUTCOME_URGENT", offerId), "Urgent: emergency services were called",
                        who + " visited and called emergency services. Our care team is calling you now."));
            }
            case "NO_ANSWER_AT_DOOR" -> {
                setDispatch(o.incidentId, "DONE", null);
                raise(o.incidentId, inc.priority, "CRITICAL");
                event(o.incidentId, user.getId(), "VISIT_NO_ANSWER", who + " reached the home but nobody answered: " + note
                        + ". Care team must act now (family, neighbours with a key, 112)");
                notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("VISIT_OUTCOME_URGENT", offerId), "Urgent: nobody answered the door",
                        who + " reached the home but nobody answered. Our care team is calling you now. If you have a key holder nearby, contact them."));
            }
            case "WRONG_ADDRESS" -> {
                // The address on file is likely wrong for everyone, so we don't send the next person there.
                setDispatch(o.incidentId, "ADDRESS_PROBLEM", null);
                raise(o.incidentId, inc.priority, "HIGH");
                event(o.incidentId, user.getId(), "VISIT_WRONG_ADDRESS", who + " couldn't find the person at the address on file: " + note
                        + ". Care team to confirm the address with the family, then search again");
                notifications.notifyFamily(inc.seniorId, o.incidentId, new Message(perVisit("ADDRESS_CHECK", offerId), "Please confirm the home address",
                        "Our responder could not find your family member at the saved address. Please check the address in CareCircle; our care team will call you."));
            }
            default -> throw ApiException.badRequest("INVALID_OUTCOME", "Unknown outcome");
        }
        return visitView(offerId);
    }

    /** Timer job: if the responder accepted but hasn't marked arrival by estimate + grace, tell the care team. */
    @Transactional
    public void onArrivalCheck(UUID offerId) {
        Optional<Offer> o = jdbc.sql("select incident_id, status, distance_m, expires_at from responder_assignments where id = :id")
                .param("id", offerId).query((rs, i) -> new Offer(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3),
                        rs.getTimestamp(4).toInstant())).optional();
        if (o.isEmpty()) return;
        lockIncident(o.get().incidentId);
        String status = jdbc.sql("select status from responder_assignments where id = :id").param("id", offerId).query(String.class).single();
        if (!"ACCEPTED".equals(status)) return;
        event(o.get().incidentId, null, "RESPONDER_LATE", "The responder has not marked arrival yet (past the estimate). Care team please call them");
    }

    // =====================================================================================
    // Hooks and views for incidents
    // =====================================================================================

    /** The incident was closed some other way: stop asking people and release whoever was going. */
    @Transactional
    public void onIncidentResolved(UUID incidentId) {
        List<UUID> told = jdbc.sql("""
                update responder_assignments set status = 'CANCELLED', reason = 'No longer needed', responded_at = coalesce(responded_at, now()),
                       version = version + 1
                where incident_id = :i and status in ('OFFERED','ACCEPTED','ARRIVED') returning responder_id
                """).param("i", incidentId).query(UUID.class).list();
        for (UUID r : told) {
            notifications.notifyUser(userOf(r), null, incidentId, new Message("VISIT_CANCELLED", "Visit no longer needed",
                    "Thank you. The person has been confirmed okay another way, so this visit is cancelled."));
        }
        if (!told.isEmpty()) event(incidentId, null, "DISPATCH_CANCELLED", "Responder requests cancelled because the alert was closed");
    }

    @Transactional(readOnly = true)
    public List<OfferView> offersFor(UUID incidentId, boolean staffView) {
        return jdbc.sql("""
                select a.id, a.wave, a.rank, u.full_name, r.phone_e164, a.distance_m, a.status, a.offered_at, a.expires_at,
                       a.responded_at, a.arrived_at, a.completed_at, a.outcome, a.outcome_note, a.reason
                from responder_assignments a join responders r on r.id = a.responder_id join users u on u.id = r.user_id
                where a.incident_id = :i order by a.wave, a.rank
                """).param("i", incidentId).query((rs, i) -> new OfferView(rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3),
                staffView ? rs.getString(4) : shortName(rs.getString(4)), staffView ? rs.getString(5) : null, rs.getInt(6),
                rs.getString(7), ResponderService.ts(rs, 8), ResponderService.ts(rs, 9), ResponderService.ts(rs, 10),
                ResponderService.ts(rs, 11), ResponderService.ts(rs, 12), rs.getString(13),
                staffView ? rs.getString(14) : null, staffView ? rs.getString(15) : null)).list();
    }

    // =====================================================================================
    // Helpers
    // =====================================================================================

    private record Inc(UUID seniorId, String status, String priority, String dispatchStatus, int wave, Double lat, Double lng) {}

    private record Offer(UUID incidentId, String status, int distanceM, Instant expiresAt) {}

    private Inc lockIncident(UUID id) {
        return jdbc.sql("""
                select i.elderly_profile_id, i.status, i.priority, i.dispatch_status, i.dispatch_wave, p.latitude, p.longitude
                from incidents i join elderly_profiles p on p.id = i.elderly_profile_id where i.id = :id for update of i
                """).param("id", id).query((rs, n) -> {
                    BigDecimal lat = rs.getBigDecimal(6), lng = rs.getBigDecimal(7);
                    return new Inc(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5),
                            lat == null ? null : lat.doubleValue(), lng == null ? null : lng.doubleValue());
                }).optional().orElseThrow(() -> ApiException.notFound("Incident"));
    }

    private Offer offer(UUID id, UUID responderId) {
        return jdbc.sql("select incident_id, status, distance_m, expires_at from responder_assignments where id = :id and responder_id = :r")
                .param("id", id).param("r", responderId)
                .query((rs, i) -> new Offer(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getTimestamp(4).toInstant()))
                .optional().orElseThrow(() -> ApiException.notFound("Visit"));
    }

    private boolean hasLiveVisit(UUID incidentId) {
        return jdbc.sql("select exists (select 1 from responder_assignments where incident_id = :i and status in ('ACCEPTED','ARRIVED'))")
                .param("i", incidentId).query(Boolean.class).single();
    }

    private boolean hasOpenOffers(UUID incidentId) {
        return jdbc.sql("select exists (select 1 from responder_assignments where incident_id = :i and status = 'OFFERED' and expires_at > :now)")
                .param("i", incidentId).param("now", Timestamp.from(clock.instant())).query(Boolean.class).single();
    }

    private void setDispatch(UUID incidentId, String status, Integer wave) {
        jdbc.sql("update incidents set dispatch_status = :s, dispatch_wave = coalesce(:w, dispatch_wave), updated_at = now() where id = :id")
                .param("s", status).param("w", wave).param("id", incidentId).update();
    }

    private void resolve(UUID id, UUID by, String outcome, String note) {
        jdbc.sql("""
                update incidents set status = 'RESOLVED', resolved_at = now(), resolved_by = :u, resolution_outcome = :o,
                       resolution_note = :n, updated_at = now(), version = version + 1 where id = :id and status <> 'RESOLVED'
                """).param("u", by).param("o", outcome).param("n", note).param("id", id).update();
        event(id, by, "RESOLVED", "Safe confirmed by responder: " + note);
    }

    private void raise(UUID id, String current, String target) {
        Map<String, Integer> rank = Map.of("LOW", 0, "MEDIUM", 1, "HIGH", 2, "CRITICAL", 3);
        if (rank.get(target) > rank.get(current)) {
            jdbc.sql("update incidents set priority = :p, status = case when status = 'OPEN' then 'ESCALATED' else status end, "
                    + "escalated_at = coalesce(escalated_at, now()), updated_at = now(), version = version + 1 where id = :id")
                    .param("p", target).param("id", id).update();
            event(id, null, "PRIORITY_RAISED", current + " → " + target);
        }
    }

    private UUID userOf(UUID responderId) {
        return jdbc.sql("select user_id from responders where id = :id").param("id", responderId).query(UUID.class).single();
    }

    private VisitView visitView(UUID offerId) {
        return jdbc.sql("""
                select a.id, a.status, i.category, i.priority, p.locality, p.city, a.distance_m, a.offered_at, a.expires_at,
                       a.responded_at, a.arrived_at, a.completed_at, a.outcome,
                       p.preferred_name, p.honorific, p.address_line1, p.address_line2, p.access_notes, p.phone_e164
                from responder_assignments a join incidents i on i.id = a.incident_id join elderly_profiles p on p.id = i.elderly_profile_id
                where a.id = :id
                """).param("id", offerId).query((rs, i) -> {
                    String status = rs.getString(2);
                    boolean live = "ACCEPTED".equals(status) || "ARRIVED".equals(status);
                    String locality = rs.getString(5);
                    String area = (locality == null || locality.isBlank() ? "" : locality + ", ") + rs.getString(6);
                    String honorific = rs.getString(15);
                    boolean critical = "CRITICAL".equals(rs.getString(4));
                    return new VisitView(rs.getObject(1, UUID.class), status, reasonFor(rs.getString(3)), rs.getString(4), area,
                            rs.getInt(7), props.etaMinutes(rs.getInt(7)), ResponderService.ts(rs, 8), ResponderService.ts(rs, 9),
                            ResponderService.ts(rs, 10), ResponderService.ts(rs, 11), ResponderService.ts(rs, 12), rs.getString(13),
                            live ? rs.getString(14) + (honorific == null ? "" : " " + honorific) : null,
                            live ? rs.getString(16) : null, live ? rs.getString(17) : null, live ? rs.getString(18) : null,
                            live ? rs.getString(19) : null,
                            "You are a welfare visitor, not medical help. If they are hurt or unwell, call 112 first"
                                    + (critical ? ". This may be an emergency." : "."));
                }).single();
    }

    /** Why the visit is needed, in plain words, with no health details. */
    static String reasonFor(String category) {
        return switch (category) {
            case "REPEATED_UNANSWERED" -> "We couldn't reach them by phone after several tries";
            case "FAMILY_REQUESTED_VISIT" -> "Their family asked for someone to check on them";
            case "EXPLICIT_HELP_REQUEST" -> "They asked for help on today's call";
            default -> "They may need help";
        };
    }

    private void event(UUID incident, UUID actor, String type, String note) {
        jdbc.sql("""
                insert into incident_events (id, incident_id, at, actor_type, actor_user_id, type, note)
                values (:id, :i, clock_timestamp(), :t, :u, :type, :n)
                """).param("id", UUID.randomUUID()).param("i", incident).param("t", actor == null ? "SYSTEM" : "USER")
                .param("u", actor).param("type", type).param("n", note == null ? null : note.length() > 1000 ? note.substring(0, 1000) : note).update();
    }

    /** Notification kinds are unique per incident and person; a second visit for the same incident needs its own. */
    private static String perVisit(String kind, UUID offerId) {
        return kind + ":" + offerId.toString().substring(0, 8);
    }

    /** "Ramesh Kumar" → "Ramesh K." (family and timeline view). */
    static String shortName(String full) {
        if (full == null || full.isBlank()) return "A responder";
        String[] parts = full.trim().split("\\s+");
        return parts.length == 1 ? parts[0] : parts[0] + " " + parts[parts.length - 1].charAt(0) + ".";
    }

    static String km(double meters) {
        return meters < 1000 ? Math.round(meters / 10.0) * 10 + " m" : String.format("%.1f km", meters / 1000.0);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static void requireStaff(User u) {
        if (!u.getRole().isStaff()) throw ApiException.forbidden("Care team only");
    }
}
