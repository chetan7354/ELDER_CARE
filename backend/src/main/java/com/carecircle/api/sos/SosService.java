package com.carecircle.api.sos;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.dispatch.DispatchProperties;
import com.carecircle.api.dispatch.Geo;
import com.carecircle.api.dispatch.NearestSelector;
import com.carecircle.api.dispatch.NearestSelector.Candidate;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import com.carecircle.api.incidents.IncidentService;
import com.carecircle.api.jobs.JobQueue;
import com.carecircle.api.notifications.NotificationService;
import com.carecircle.api.notifications.NotificationService.Message;
import com.carecircle.api.sos.SosDtos.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-tap emergency help, booked like a ride.
 *
 * <pre>
 *  press ─► SEARCHING ─► ASSIGNED ─► ARRIVED ─► (TO_HOSPITAL) ─► COMPLETED
 *              │  ▲          │
 *              │  └──────────┘ helper can't come, or "find someone else"
 *              └─► NO_HELPER   nobody found in time: said plainly, with 112 / 108. A late accept still counts
 *  any open state ─► CANCELLED by the person, their family or the care team
 * </pre>
 *
 * Differences from the welfare-visit dispatch: several people and the nearest hospital are asked at the
 * same moment; asking the next round never withdraws the earlier requests; and the search keeps
 * looking for helpers who come on duty while it runs.
 *
 * Only VERIFIED helpers are ever asked. Every state change locks the request row first, so accepts,
 * cancels and timers for one emergency run one at a time; unique indexes back this up.
 *
 * Consent: pressing the button is the senior's own request for someone to come. When a family member
 * presses it for them, we act without the recorded home-visit consent because it is an emergency; the
 * press is audited with who did it.
 */
@Service
public class SosService {
    public static final String JOB_ROUND = "SOS_ROUND";
    private static final SecureRandom RANDOM = new SecureRandom();
    /** A phone this close to the saved home address counts as "at home", so the address helps the helper. */
    private static final double AT_HOME_METERS = 300;

    private final JdbcClient jdbc;
    private final AccessPolicy access;
    private final IncidentService incidents;
    private final NotificationService notifications;
    private final JobQueue jobs;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final SosProperties props;
    private final DispatchProperties dispatchProps;
    private final Clock clock;

    public SosService(JdbcClient jdbc, AccessPolicy access, IncidentService incidents, NotificationService notifications,
                      JobQueue jobs, AuditService audit, RateLimiter rateLimiter, SosProperties props,
                      DispatchProperties dispatchProps, Clock clock) {
        this.jdbc = jdbc;
        this.access = access;
        this.incidents = incidents;
        this.notifications = notifications;
        this.jobs = jobs;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.dispatchProps = dispatchProps;
        this.clock = clock;
    }

    // =====================================================================================
    // Pressing the button
    // =====================================================================================

    @Transactional
    public SosView start(User user, StartRequest req) {
        Point device = Point.of(req.latitude(), req.longitude(), req.accuracyM());
        if (req.seniorId() == null) {
            if (user.getRole().isStaff()) throw ApiException.forbidden("Care-team accounts can't book help for themselves");
            Optional<UUID> open = jdbc.sql("select id from sos_requests where requested_by = :u and source = 'SELF' and ended_at is null")
                    .param("u", user.getId()).query(UUID.class).optional();
            if (open.isPresent()) return pressedAgain(open.get(), device);
            rateLimiter.check("sos:user:" + user.getId(), 10, 3600);
            String phone = req.contactPhone() != null ? req.contactPhone() : user.getPhoneE164();
            return view(create("SELF", user.getId(), null, user.getFullName(), phone, req.need(), device, "DEVICE"));
        }
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("Only their family can do this");
        ElderlyProfile senior = access.require(user, req.seniorId(), Capability.VIEW).senior();
        // A family member may be in another city, so their own position is never used for the parent.
        return view(startForSenior(senior, "FAMILY", user.getId(), req.need(), null));
    }

    /** From the family (device = null: go to the saved home) or from the parent's own button. */
    UUID startForSenior(ElderlyProfile senior, String source, UUID userId, String need, Point device) {
        Optional<UUID> open = openForSenior(senior.getId());
        if (open.isPresent()) {
            pressedAgain(open.get(), device);
            return open.get();
        }
        rateLimiter.check("sos:senior:" + senior.getId(), 10, 3600);
        Point home = senior.getLatitude() == null ? null
                : new Point(senior.getLatitude().doubleValue(), senior.getLongitude().doubleValue(), null);
        String name = senior.getPreferredName() + (senior.getHonorific() == null ? "" : " " + senior.getHonorific());
        // A vague position (no GPS fix, only the network) can be kilometres off; the saved home is the better guess then.
        if (device != null && home != null && device.accuracyM() != null && device.accuracyM() > 500) device = null;
        return create(source, userId, senior.getId(), name, senior.getPhoneE164(), need,
                device != null ? device : home, device != null ? "DEVICE" : "HOME");
    }

    Optional<UUID> openForSenior(UUID seniorId) {
        return jdbc.sql("select id from sos_requests where elderly_profile_id = :s and ended_at is null")
                .param("s", seniorId).query(UUID.class).optional();
    }

    private UUID create(String source, UUID userId, UUID seniorId, String name, String phone, String need, Point at, String locationSource) {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        long seq = jdbc.sql("select nextval('sos_ref_seq')").query(Long.class).single();
        int inserted = jdbc.sql("""
                insert into sos_requests (id, reference, source, requested_by, elderly_profile_id, person_name, contact_phone, need,
                                          latitude, longitude, location_accuracy_m, location_source, status, safety_code, search_until, created_at)
                values (:id, :ref, :src, :u, :s, :name, :phone, :need, :lat, :lng, :acc, :ls, 'NO_HELPER', :code, :until, :now)
                on conflict do nothing
                """).param("id", id).param("ref", String.format("SOS-%06d", seq)).param("src", source).param("u", userId)
                .param("s", seniorId).param("name", name).param("phone", phone).param("need", need)
                .param("lat", at == null ? null : at.latDb()).param("lng", at == null ? null : at.lngDb())
                .param("acc", at == null ? null : at.accuracyM()).param("ls", at == null ? null : locationSource)
                .param("code", String.format("%04d", RANDOM.nextInt(10_000))).param("until", Timestamp.from(now))
                .param("now", Timestamp.from(now)).update();
        if (inserted == 0) { // pressed twice at the same moment: join the one that won
            return (seniorId != null ? openForSenior(seniorId)
                    : jdbc.sql("select id from sos_requests where requested_by = :u and source = 'SELF' and ended_at is null")
                            .param("u", userId).query(UUID.class).optional())
                    .orElseThrow(() -> ApiException.conflict("TRY_AGAIN", "Please press the button again"));
        }
        audit.record(Entry.of(userId, "SOS_STARTED", "sos_request", id, seniorId).withDetails(Map.of("source", source, "need", need)));
        if (seniorId != null) {
            // The alert gives the family, the dashboard and the care team everything they already have for emergencies.
            boolean alertAlreadyOpen = jdbc.sql("select exists (select 1 from incidents where elderly_profile_id = :s and category = 'SOS_BUTTON' and status <> 'RESOLVED')")
                    .param("s", seniorId).query(Boolean.class).single();
            UUID incident = incidents.open(seniorId, IncidentService.SOS_BUTTON, "CRITICAL",
                    "SENIOR_BUTTON".equals(source) ? "SENIOR_BUTTON" : "FAMILY", null, null, userId);
            jdbc.sql("update sos_requests set incident_id = :i where id = :id").param("i", incident).param("id", id).update();
            // A new alert tells the family by itself; an alert still open from an earlier press does not.
            if (alertAlreadyOpen) {
                tellFamily(lock(id), "SOS_AGAIN:" + shortId(id), "EMERGENCY: " + name + " needs help again",
                        "The emergency button was pressed again for " + name + ". Please call them now and open CareCircle to follow it live. "
                                + "For an ambulance call 112 or 108.");
            }
        }
        if (at != null) beginSearch(id);
        else note(lock(id), null, "SOS_NO_LOCATION", "Help was asked for but we don't know where they are. Care team to call them now");
        return id;
    }

    /** Pressing again never makes a second emergency. It adds a missing location and restarts a search that had ended. */
    private SosView pressedAgain(UUID id, Point device) {
        Req r = lock(id);
        if (device != null && !"DEVICE".equals(r.locationSource) && r.isSearchable()) saveLocation(id, device);
        r = lock(id);
        if ("NO_HELPER".equals(r.status) && r.lat != null) beginSearch(id);
        return view(id);
    }

    @Transactional
    public SosView setLocation(User user, UUID id, PointRequest req) {
        Req r = lockAsRequester(user, id);
        if (!"SELF".equals(r.source)) throw ApiException.forbidden("Only the person's own phone can set where they are");
        if (r.ended()) throw ApiException.conflict("SOS_ENDED", "This request has ended");
        saveLocation(id, Point.of(req.latitude(), req.longitude(), req.accuracyM()));
        if (r.lat == null) beginSearch(id);
        return view(id);
    }

    private void saveLocation(UUID id, Point p) {
        jdbc.sql("update sos_requests set latitude = :lat, longitude = :lng, location_accuracy_m = :acc, location_source = 'DEVICE' where id = :id")
                .param("lat", p.latDb()).param("lng", p.lngDb()).param("acc", p.accuracyM()).param("id", id).update();
    }

    // =====================================================================================
    // Searching
    // =====================================================================================

    /** Starts (or restarts) the clock and asks the first helpers now. Caller holds or has just created the row. */
    void beginSearch(UUID id) {
        jdbc.sql("update sos_requests set status = 'SEARCHING', search_until = :until where id = :id")
                .param("until", Timestamp.from(clock.instant().plus(Duration.ofMinutes(props.searchMinutes())))).param("id", id).update();
        nextRound(id);
    }

    /** Timer job. Idempotent: an older round's timer, or one after someone accepted, does nothing. */
    @Transactional
    public void onRoundDue(UUID id, int round) {
        Req r = lock(id);
        if ("SEARCHING".equals(r.status) && r.round == round) nextRound(id);
    }

    void nextRound(UUID id) {
        Req r = lock(id);
        Instant now = clock.instant();
        if (!now.isBefore(r.searchUntil)) {
            jdbc.sql("update sos_requests set status = 'NO_HELPER' where id = :id").param("id", id).update();
            note(r, null, "SOS_NO_HELPER", "Nobody accepted in " + props.searchMinutes() + " minutes. Care team must act now (112 / 108, family, neighbours)");
            tellFamily(r, "SOS_NO_HELPER:" + shortId(r.id) + ":" + r.round, "Urgent: no helper found yet for " + r.name,
                    "Nobody nearby has accepted yet. Please call " + r.name + " now, and call 112 or 108 for an ambulance.");
            return;
        }
        int round = r.round + 1;
        List<Candidate> picked = new ArrayList<>();
        if (!"AMBULANCE".equals(r.need)) picked.addAll(NearestSelector.nearest(candidates(r, "PERSON"), props.peoplePerRound()));
        int people = picked.size();
        picked.addAll(NearestSelector.nearest(candidates(r, "HOSPITAL"), props.hospitalsPerRound()));
        for (int i = 0; i < picked.size(); i++) {
            Candidate c = picked.get(i);
            jdbc.sql("""
                    insert into sos_offers (id, sos_id, responder_id, round, distance_m, exclusive, status, offered_at)
                    values (:id, :s, :r, :round, :d, :ex, 'OFFERED', :now)
                    """).param("id", UUID.randomUUID()).param("s", id).param("r", c.responderId()).param("round", round)
                    .param("d", c.distanceMeters()).param("ex", i < people).param("now", Timestamp.from(now)).update();
            notifyHelper(c.responderId(), new Message("SOS_OFFER", "EMERGENCY near you: can you go now?",
                    "Someone about " + km(c.distanceMeters()) + " from you needs help right now. Open CareCircle and accept if you can go. "
                            + "The first person to accept goes."));
        }
        jdbc.sql("update sos_requests set round = :r where id = :id").param("r", round).param("id", id).update();
        if (!picked.isEmpty()) {
            note(r, null, "SOS_ASKED", "Asked " + people + " nearby helper(s) and " + (picked.size() - people) + " hospital(s)");
        }
        Instant next = now.plusSeconds(props.roundSeconds());
        jobs.enqueue(JOB_ROUND, Map.of("sosId", id.toString(), "round", round),
                next.isAfter(r.searchUntil) ? r.searchUntil : next, "sos-round:" + id + ":" + round);
    }

    /** Same two-step search as welfare visits: geohash cells narrow the rows, haversine gives the exact distance. */
    private List<Candidate> candidates(Req r, String kind) {
        boolean hospital = "HOSPITAL".equals(kind);
        double maxKm = hospital ? props.hospitalRadiusKm() : dispatchProps.maxRadiusKm();
        Geo.Cover cover = Geo.cover(r.lat, r.lng, maxKm);
        int p = Math.max(3, Math.min(6, cover.precision()));
        List<String> cells = cover.cells().stream().map(c -> c.substring(0, Math.min(p, c.length()))).distinct().toList();
        Instant now = clock.instant();
        // p is an int we chose (3..6), never user input; it must be a literal for the partial index to match.
        // A hospital doesn't move, so only people need a recent location.
        String sql = """
                select r.id, coalesce(r.organisation_name, u.full_name), r.latitude, r.longitude, r.service_radius_km, r.location_updated_at
                from responders r join users u on u.id = r.user_id
                where r.verification_status = 'VERIFIED' and r.available and u.status = 'ACTIVE'
                  and left(r.geohash, %d) in (:cells) and r.kind = :kind
                  and (r.kind = 'HOSPITAL' or r.location_updated_at > :fresh)
                  and (:need <> 'HOSPITAL_RIDE' or r.has_vehicle)
                  and u.id is distinct from :requester
                  and not exists (select 1 from sos_offers o where o.responder_id = r.id and o.sos_id = :sos)
                  and (r.kind = 'HOSPITAL' or (
                       not exists (select 1 from sos_offers o where o.responder_id = r.id and o.status in ('ACCEPTED','ARRIVED','TO_HOSPITAL'))
                       and not exists (select 1 from responder_assignments a where a.responder_id = r.id and a.status in ('ACCEPTED','ARRIVED'))))
                """.formatted(p);
        List<Candidate> out = new ArrayList<>();
        jdbc.sql(sql).param("cells", cells).param("kind", kind).param("need", r.need).param("requester", r.requestedBy, java.sql.Types.OTHER)
                .param("sos", r.id).param("fresh", Timestamp.from(now.minus(Duration.ofHours(dispatchProps.locationMaxAgeHours()))))
                .query((rs, i) -> {
                    double d = Geo.distanceMeters(r.lat, r.lng, rs.getBigDecimal(3).doubleValue(), rs.getBigDecimal(4).doubleValue());
                    if (d <= Math.min(maxKm, rs.getBigDecimal(5).doubleValue()) * 1000) {
                        out.add(new Candidate(rs.getObject(1, UUID.class), rs.getString(2), (int) Math.round(d),
                                Math.max(0, Duration.between(rs.getTimestamp(6).toInstant(), now).toSeconds())));
                    }
                    return null;
                }).list();
        return out;
    }

    // =====================================================================================
    // Cancelling and replacing the helper
    // =====================================================================================

    @Transactional
    public SosView cancel(User user, UUID id) {
        Req r = lockAsRequester(user, id);
        cancel(r, user.getId());
        return view(id);
    }

    void cancel(Req r, UUID actor) {
        if (r.ended()) return;
        end(r, "CANCELLED", null, null);
        audit.record(Entry.of(actor, "SOS_CANCELLED", "sos_request", r.id, r.seniorId));
        note(r, actor, "SOS_CANCELLED", "The help request was cancelled. Care team to confirm they are okay before closing this alert");
        tellFamily(r, "SOS_CANCELLED:" + shortId(r.id), "The help request for " + r.name + " was cancelled",
                "It was cancelled from their phone or by family. Please call " + r.name + " to make sure they are okay.");
    }

    /** "This helper isn't coming": release them and ask everyone else again. */
    @Transactional
    public SosView findAnother(User user, UUID id) {
        findAnother(lockAsRequester(user, id), user.getId());
        return view(id);
    }

    void findAnother(Req r, UUID actor) {
        if (!"ASSIGNED".equals(r.status)) throw ApiException.conflict("NOT_ON_THE_WAY", "There is no helper on the way to replace");
        UUID helper = jdbc.sql("update sos_offers set status = 'REPLACED', ended_at = :now where sos_id = :s and status = 'ACCEPTED' returning responder_id")
                .param("now", Timestamp.from(clock.instant())).param("s", r.id).query(UUID.class).single();
        notifyHelper(helper, new Message("SOS_REPLACED", "You are no longer needed for this emergency",
                "The person asked for someone else. Please don't go there."));
        note(r, actor, "SOS_FIND_ANOTHER", "Asked for a different helper");
        searchAgain(r.id);
    }

    /** After losing a helper: everyone who had missed out may accept again, and new people are asked at once. */
    void searchAgain(UUID id) {
        List<UUID> again = jdbc.sql("update sos_offers set status = 'OFFERED' where sos_id = :s and status = 'TAKEN' returning responder_id")
                .param("s", id).query(UUID.class).list();
        for (UUID h : again) {
            notifyHelper(h, new Message("SOS_OFFER", "EMERGENCY near you: help is needed again",
                    "The helper who was going can't make it. Open CareCircle and accept if you can go now."));
        }
        beginSearch(id);
    }

    /** Ends the request and releases every helper still waiting or on the way. */
    void end(Req r, String status, String outcome, String note) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("update sos_requests set status = :st, outcome = :o, outcome_note = :n, ended_at = :now where id = :id")
                .param("st", status).param("o", outcome).param("n", note).param("now", now).param("id", r.id).update();
        List<UUID> going = jdbc.sql("""
                update sos_offers set status = 'CANCELLED', ended_at = :now
                where sos_id = :s and status in ('ACCEPTED','ARRIVED','TO_HOSPITAL') returning responder_id
                """).param("now", now).param("s", r.id).query(UUID.class).list();
        jdbc.sql("update sos_offers set status = 'CANCELLED', ended_at = :now where sos_id = :s and status = 'OFFERED'")
                .param("now", now).param("s", r.id).update();
        for (UUID h : going) {
            notifyHelper(h, new Message("SOS_CANCELLED", "The emergency request was cancelled",
                    "Thank you for responding. You don't need to go any more."));
        }
    }

    // =====================================================================================
    // Reading
    // =====================================================================================

    /** Open emergencies this person should see: their own, and those of parents they care for. */
    @Transactional(readOnly = true)
    public List<SosView> active(User user) {
        return jdbc.sql("""
                select s.id from sos_requests s where s.ended_at is null and (
                    (s.source = 'SELF' and s.requested_by = :u)
                    or exists (select 1 from family_relationships f where f.elderly_profile_id = s.elderly_profile_id
                               and f.user_id = :u and f.status = 'ACTIVE'))
                order by s.created_at desc
                """).param("u", user.getId()).query(UUID.class).list().stream().map(this::view).toList();
    }

    @Transactional
    public SosView get(User user, UUID id) {
        requireRequester(user, find(id, false));
        return view(id);
    }

    @Transactional(readOnly = true)
    public List<SosView> forStaff(User user) {
        requireStaff(user);
        return jdbc.sql("""
                select id from sos_requests where ended_at is null or ended_at > :since
                order by (ended_at is null) desc, created_at desc limit 50
                """).param("since", Timestamp.from(clock.instant().minus(Duration.ofHours(24))))
                .query(UUID.class).list().stream().map(this::view).toList();
    }

    @Transactional
    public SosView closeByStaff(User user, UUID id, CloseRequest req) {
        requireStaff(user);
        Req r = lock(id);
        if (r.ended()) throw ApiException.conflict("SOS_ENDED", "This request has already ended");
        end(r, "CANCELLED", null, req.note().trim());
        jdbc.sql("update sos_requests set closed_by_staff = :u where id = :id").param("u", user.getId()).param("id", id).update();
        note(r, user.getId(), "SOS_CLOSED_BY_CARE_TEAM", req.note().trim());
        audit.record(Entry.of(user.getId(), "SOS_CLOSED_BY_STAFF", "sos_request", id, r.seniorId));
        return view(id);
    }

    SosView view(UUID id) {
        record Asked(int people, int hospitals) {}
        Asked asked = jdbc.sql("select count(*) filter (where exclusive), count(*) filter (where not exclusive) from sos_offers where sos_id = :s")
                .param("s", id).query((rs, i) -> new Asked(rs.getInt(1), rs.getInt(2))).single();
        Req r = find(id, false);
        boolean helping = List.of("ASSIGNED", "ARRIVED", "TO_HOSPITAL").contains(r.status);
        HelperView helper = helping ? helper(r) : null;
        return new SosView(r.id, r.reference, r.status, r.source, r.need, r.name, r.seniorId, r.incidentId, r.lat, r.lng, r.locationSource,
                r.createdAt, r.searchUntil, asked.people(), asked.hospitals(), helping ? r.code : null, helper, r.hospitalName, r.outcome,
                r.endedAt, r.phone);
    }

    private HelperView helper(Req r) {
        return jdbc.sql("""
                select u.full_name, h.organisation_name, h.kind, h.phone_e164, h.has_vehicle, o.distance_m, h.latitude, h.longitude,
                       h.location_updated_at, o.accepted_at, o.arrived_at, o.status
                from sos_offers o join responders h on h.id = o.responder_id join users u on u.id = h.user_id
                where o.sos_id = :s and o.status in ('ACCEPTED','ARRIVED','TO_HOSPITAL')
                """).param("s", r.id).query((rs, i) -> {
                    boolean onTheWay = "ACCEPTED".equals(rs.getString(12));
                    Instant accepted = ts(rs, 10), seen = ts(rs, 9);
                    // A hospital's pin is the building, not the ambulance, so it is never shown as live movement.
                    boolean live = onTheWay && "PERSON".equals(rs.getString(3)) && rs.getBigDecimal(7) != null;
                    int d = live ? (int) Math.round(Geo.distanceMeters(r.lat, r.lng, rs.getBigDecimal(7).doubleValue(), rs.getBigDecimal(8).doubleValue()))
                            : rs.getInt(6);
                    return new HelperView(helperName(rs.getString(1), rs.getString(2)), rs.getString(3), rs.getString(4), rs.getBoolean(5), d,
                            onTheWay ? props.etaMinutes(d) : null, live ? rs.getBigDecimal(7).doubleValue() : null,
                            live ? rs.getBigDecimal(8).doubleValue() : null, live ? seen : null, accepted, ts(rs, 11));
                }).single();
    }

    // =====================================================================================
    // Shared helpers
    // =====================================================================================

    record Point(double lat, double lng, Integer accuracyM) {
        static Point of(Double lat, Double lng, Integer accuracyM) {
            return lat == null || lng == null ? null : new Point(lat, lng, accuracyM);
        }
        BigDecimal latDb() { return BigDecimal.valueOf(lat).setScale(6, RoundingMode.HALF_UP); }
        BigDecimal lngDb() { return BigDecimal.valueOf(lng).setScale(6, RoundingMode.HALF_UP); }
    }

    record Req(UUID id, String reference, String source, UUID requestedBy, UUID seniorId, UUID incidentId, String name, String phone,
               String need, Double lat, Double lng, String locationSource, String status, String code, int round, Instant searchUntil,
               String hospitalName, String outcome, Instant createdAt, Instant endedAt) {
        boolean ended() { return endedAt != null; }
        boolean isSearchable() { return "SEARCHING".equals(status) || "NO_HELPER".equals(status); }
    }

    Req lock(UUID id) { return find(id, true); }

    Req find(UUID id, boolean forUpdate) {
        return jdbc.sql("""
                select id, reference, source, requested_by, elderly_profile_id, incident_id, person_name, contact_phone, need, latitude,
                       longitude, location_source, status, safety_code, round, search_until, hospital_name, outcome, created_at, ended_at
                from sos_requests where id = :id
                """ + (forUpdate ? " for update" : "")).param("id", id).query((rs, i) -> new Req(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getString(3), rs.getObject(4, UUID.class), rs.getObject(5, UUID.class), rs.getObject(6, UUID.class), rs.getString(7),
                rs.getString(8), rs.getString(9), dbl(rs, 10), dbl(rs, 11), rs.getString(12), rs.getString(13), rs.getString(14),
                rs.getInt(15), ts(rs, 16), rs.getString(17), rs.getString(18), ts(rs, 19), ts(rs, 20)))
                .optional().orElseThrow(() -> ApiException.notFound("Request"));
    }

    private Req lockAsRequester(User user, UUID id) {
        Req r = lock(id);
        requireRequester(user, r);
        return r;
    }

    /** The person themselves, the parent's family, or the care team. Anyone else gets "not found". */
    private void requireRequester(User user, Req r) {
        if (user.getRole().isStaff() || ("SELF".equals(r.source) && user.getId().equals(r.requestedBy))) return;
        if (r.seniorId == null) throw ApiException.notFound("Request");
        access.require(user, r.seniorId, Capability.VIEW);
    }

    /** True when the exact spot is the senior's saved home, so the written address and access notes are useful. */
    boolean atHome(Req r, ElderlyProfile senior) {
        if ("HOME".equals(r.locationSource)) return true;
        return r.lat != null && senior.getLatitude() != null
                && Geo.distanceMeters(r.lat, r.lng, senior.getLatitude().doubleValue(), senior.getLongitude().doubleValue()) <= AT_HOME_METERS;
    }

    /** Writes to the senior's alert timeline, when there is one. */
    void note(Req r, UUID actor, String type, String text) {
        UUID incident = r.incidentId != null ? r.incidentId
                : jdbc.sql("select incident_id from sos_requests where id = :id").param("id", r.id).query(UUID.class).optional().orElse(null);
        if (incident != null) incidents.addEvent(incident, actor, type, text);
    }

    void tellFamily(Req r, String kind, String title, String body) {
        if (r.seniorId != null) notifications.notifyFamily(r.seniorId, r.incidentId, new Message(kind, title, body));
    }

    private void notifyHelper(UUID responderId, Message m) {
        UUID user = jdbc.sql("select user_id from responders where id = :id").param("id", responderId).query(UUID.class).single();
        notifications.notifyUser(user, null, null, m);
    }

    /** "Ramesh Kumar" → "Ramesh K."; a hospital is shown by its own name. */
    static String helperName(String fullName, String organisation) {
        if (organisation != null) return organisation;
        String[] parts = fullName.trim().split("\\s+");
        return parts.length == 1 ? parts[0] : parts[0] + " " + parts[parts.length - 1].charAt(0) + ".";
    }

    static String shortId(UUID id) { return id.toString().substring(0, 8); }

    static String km(int meters) {
        return meters < 1000 ? Math.round(meters / 10.0) * 10 + " m" : String.format("%.1f km", meters / 1000.0);
    }

    static Instant ts(ResultSet rs, int i) throws SQLException {
        Timestamp t = rs.getTimestamp(i);
        return t == null ? null : t.toInstant();
    }

    private static Double dbl(ResultSet rs, int i) throws SQLException {
        BigDecimal b = rs.getBigDecimal(i);
        return b == null ? null : b.doubleValue();
    }

    private static void requireStaff(User u) {
        if (!u.getRole().isStaff()) throw ApiException.forbidden("Care team only");
    }
}
