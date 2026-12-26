package com.carecircle.api.sos;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.dispatch.ResponderService;
import com.carecircle.api.dispatch.ResponderService.Self;
import com.carecircle.api.identity.User;
import com.carecircle.api.sos.SosDtos.*;
import com.carecircle.api.sos.SosService.Req;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The helper's side of an emergency: accept, go, arrive, take to hospital, say what happened. */
@Service
public class SosHelperService {
    private static final Set<String> LIVE = Set.of("ACCEPTED", "ARRIVED", "TO_HOSPITAL");

    private final JdbcClient jdbc;
    private final SosService sos;
    private final ResponderService responders;
    private final ElderlyProfileRepository seniors;
    private final SosProperties props;
    private final AuditService audit;
    private final Clock clock;

    public SosHelperService(JdbcClient jdbc, SosService sos, ResponderService responders, ElderlyProfileRepository seniors,
                            SosProperties props, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.sos = sos;
        this.responders = responders;
        this.seniors = seniors;
        this.props = props;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<HelperJobView> jobs(User user) {
        Self me = responders.requireResponder(user);
        return jdbc.sql("""
                select id from sos_offers where responder_id = :r and (status in ('OFFERED','ACCEPTED','ARRIVED','TO_HOSPITAL') or offered_at > :since)
                order by case when status in ('ACCEPTED','ARRIVED','TO_HOSPITAL') then 0 when status = 'OFFERED' then 1 else 2 end, offered_at desc limit 30
                """).param("r", me.id()).param("since", Timestamp.from(clock.instant().minus(Duration.ofDays(7))))
                .query(UUID.class).list().stream().map(this::view).toList();
    }

    /** First accept wins. Also allowed after the search gave up: late help is still help. */
    @Transactional
    public HelperJobView accept(User user, UUID offerId) {
        Self me = responders.requireResponder(user);
        if (!"VERIFIED".equals(me.status())) throw ApiException.forbidden("Only verified helpers can accept");
        Req r = sos.lock(offer(offerId, me).sosId);
        Offer o = offer(offerId, me);
        if (r.ended()) throw ApiException.conflict("NO_LONGER_NEEDED", "This emergency has ended. You don't need to go");
        if ("ACCEPTED".equals(o.status)) return view(offerId); // pressed twice
        if (!"OFFERED".equals(o.status) || !r.isSearchable()) throw ApiException.conflict("ALREADY_TAKEN", "Someone else is already going. Thank you");
        if (o.exclusive && responders.lockAndCheckBusy(me.id())) {
            throw ApiException.conflict("ALREADY_ON_A_VISIT", "Finish your current visit before accepting another");
        }
        Timestamp now = Timestamp.from(clock.instant());
        int n = jdbc.sql("update sos_offers set status = 'ACCEPTED', accepted_at = :now where id = :id and status = 'OFFERED'")
                .param("now", now).param("id", offerId).update();
        if (n == 0) throw ApiException.conflict("NOT_POSSIBLE_NOW", "This request is no longer open"); // their account was closed meanwhile
        jdbc.sql("update sos_offers set status = 'TAKEN' where sos_id = :s and status = 'OFFERED'").param("s", r.id()).update();
        setStatus(r.id(), "ASSIGNED");
        String who = name(user, me);
        int eta = props.etaMinutes(o.distanceM);
        audit.record(Entry.of(user.getId(), "SOS_ACCEPTED", "sos_request", r.id(), r.seniorId()));
        sos.note(r, user.getId(), "SOS_HELPER_ACCEPTED", who + " accepted and is coming (" + SosService.km(o.distanceM) + ", about " + eta + " min, estimate)");
        sos.tellFamily(r, "SOS_ACCEPTED:" + SosService.shortId(offerId), who + " is going to " + r.name(),
                who + " accepted the emergency request and should reach in about " + eta + " minutes (estimate). Open CareCircle to follow them live.");
        return view(offerId);
    }

    @Transactional
    public HelperJobView decline(User user, UUID offerId) {
        Self me = responders.requireResponder(user);
        Req r = sos.lock(offer(offerId, me).sosId);
        change(offerId, "DECLINED", "('OFFERED','TAKEN')", "ended_at", "This request is no longer open");
        // Don't wait for the timer when everyone asked so far has said no.
        boolean anyoneLeft = jdbc.sql("select exists (select 1 from sos_offers where sos_id = :s and status = 'OFFERED')")
                .param("s", r.id()).query(Boolean.class).single();
        if ("SEARCHING".equals(r.status()) && !anyoneLeft) sos.nextRound(r.id());
        return view(offerId);
    }

    /** After accepting: "I can't make it after all." The search starts again at once. */
    @Transactional
    public HelperJobView withdraw(User user, UUID offerId) {
        Self me = responders.requireResponder(user);
        Req r = sos.lock(offer(offerId, me).sosId);
        change(offerId, "WITHDRAWN", "('ACCEPTED')", "ended_at", "You can only do this before you arrive");
        sos.note(r, user.getId(), "SOS_HELPER_WITHDREW", name(user, me) + " can't make it. Asking others again");
        sos.searchAgain(r.id());
        return view(offerId);
    }

    @Transactional
    public HelperJobView arrive(User user, UUID offerId) {
        Self me = responders.requireResponder(user);
        Req r = sos.lock(offer(offerId, me).sosId);
        change(offerId, "ARRIVED", "('ACCEPTED')", "arrived_at", "Accept the request first");
        setStatus(r.id(), "ARRIVED");
        String who = name(user, me);
        sos.note(r, user.getId(), "SOS_HELPER_ARRIVED", who + " has reached them");
        sos.tellFamily(r, "SOS_ARRIVED:" + SosService.shortId(offerId), who + " has reached " + r.name(), who + " is with them now.");
        return view(offerId);
    }

    @Transactional
    public HelperJobView toHospital(User user, UUID offerId, ToHospitalRequest req) {
        Self me = responders.requireResponder(user);
        Req r = sos.lock(offer(offerId, me).sosId);
        change(offerId, "TO_HOSPITAL", "('ARRIVED')", null, "Mark that you have reached them first");
        String hospital = blankToNull(req.hospitalName());
        jdbc.sql("update sos_requests set status = 'TO_HOSPITAL', hospital_name = :h where id = :id").param("h", hospital).param("id", r.id()).update();
        String where = hospital == null ? "hospital" : hospital;
        sos.note(r, user.getId(), "SOS_TO_HOSPITAL", name(user, me) + " is taking them to " + where);
        sos.tellFamily(r, "SOS_TO_HOSPITAL:" + SosService.shortId(offerId), r.name() + " is being taken to " + where,
                name(user, me) + " is taking them to " + where + ". Please go there or call them.");
        return view(offerId);
    }

    @Transactional
    public HelperJobView complete(User user, UUID offerId, CompleteRequest req) {
        Self me = responders.requireResponder(user);
        Req r = sos.lock(offer(offerId, me).sosId);
        String note = blankToNull(req.note());
        if ("PERSON_NOT_FOUND".equals(req.outcome()) && note == null) {
            throw ApiException.badRequest("NOTE_REQUIRED", "Please say where you looked");
        }
        change(offerId, "COMPLETED", "('ARRIVED','TO_HOSPITAL')", "ended_at", "Mark that you have reached them first");
        sos.end(r, "COMPLETED", req.outcome(), note);
        String who = name(user, me);
        String text = switch (req.outcome()) {
            case "HELPED_AT_PLACE" -> who + " helped them where they were";
            case "REACHED_HOSPITAL" -> who + " brought them to " + (r.hospitalName() == null ? "hospital" : r.hospitalName());
            case "HANDED_TO_AMBULANCE" -> who + " handed them over to an ambulance";
            case "PERSON_NOT_FOUND" -> who + " could not find them";
            default -> who + " reports it was a false alarm";
        };
        audit.record(Entry.of(user.getId(), "SOS_COMPLETED", "sos_request", r.id(), r.seniorId()).withDetails(Map.of("outcome", req.outcome())));
        sos.note(r, user.getId(), "SOS_" + req.outcome(), text + (note == null ? "" : ": " + note) + ". Care team to confirm before closing this alert");
        boolean lost = "PERSON_NOT_FOUND".equals(req.outcome());
        sos.tellFamily(r, "SOS_OUTCOME:" + SosService.shortId(offerId), lost ? "Urgent: the helper could not find " + r.name() : "Update about " + r.name(),
                text + "." + (lost ? " Please call them now, and call 112 if you can't reach them." : " Please call them or the helper for details."));
        return view(offerId);
    }

    // ---------- helpers ----------

    private record Offer(UUID sosId, String status, int distanceM, boolean exclusive) {}

    private Offer offer(UUID id, Self me) {
        return jdbc.sql("select sos_id, status, distance_m, exclusive from sos_offers where id = :id and responder_id = :r")
                .param("id", id).param("r", me.id())
                .query((rs, i) -> new Offer(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getBoolean(4)))
                .optional().orElseThrow(() -> ApiException.notFound("Request"));
    }

    /** Moves the offer on only from an allowed state. The SQL fragments are constants from this class, never input. */
    private void change(UUID offerId, String to, String from, String timeColumn, String otherwise) {
        int n = jdbc.sql("update sos_offers set status = :to" + (timeColumn == null ? "" : ", " + timeColumn + " = :now")
                        + " where id = :id and status in " + from)
                .param("to", to).param("id", offerId).param("now", Timestamp.from(clock.instant())).update();
        if (n == 0) throw ApiException.conflict("NOT_POSSIBLE_NOW", otherwise);
    }

    private void setStatus(UUID sosId, String status) {
        jdbc.sql("update sos_requests set status = :s where id = :id").param("s", status).param("id", sosId).update();
    }

    private static String name(User user, Self me) { return SosService.helperName(user.getFullName(), me.organisation()); }

    private HelperJobView view(UUID offerId) {
        record Row(UUID sosId, String status, int distance, Instant offered, Instant accepted, Instant arrived, Instant ended) {}
        Row o = jdbc.sql("select sos_id, status, distance_m, offered_at, accepted_at, arrived_at, ended_at from sos_offers where id = :id")
                .param("id", offerId).query((rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), SosService.ts(rs, 4),
                        SosService.ts(rs, 5), SosService.ts(rs, 6), SosService.ts(rs, 7))).single();
        Req r = sos.find(o.sosId, false);
        boolean live = LIVE.contains(o.status);
        ElderlyProfile s = r.seniorId() == null ? null : seniors.findById(r.seniorId()).orElse(null);
        boolean home = s != null && sos.atHome(r, s);
        String area = !home ? null : (s.getLocality() == null ? "" : s.getLocality() + ", ") + s.getCity();
        String address = !live || !home ? null
                : String.join(", ", java.util.stream.Stream.of(s.getAddressLine1(), s.getAddressLine2(), s.getLocality(), s.getCity(), s.getPostalCode())
                        .filter(x -> x != null && !x.isBlank()).toList());
        return new HelperJobView(offerId, o.status, r.need(), s != null, area, o.distance, props.etaMinutes(o.distance), o.offered, o.accepted,
                o.arrived, o.ended, live ? r.name() : null, live ? r.lat() : null, live ? r.lng() : null, address,
                live && home ? s.getAccessNotes() : null, live ? r.phone() : null, live ? r.code() : null, live ? r.hospitalName() : null);
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
