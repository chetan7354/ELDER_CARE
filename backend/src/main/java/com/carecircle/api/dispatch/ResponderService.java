package com.carecircle.api.dispatch;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.dispatch.ResponderDtos.*;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Responder profiles. A responder is a local person who can go and check on a senior (a welfare
 * visit). They are not medical staff and the product never presents them as such.
 * Rules: sign-up starts PENDING; only a care-team member with RESPONDER_VERIFY can verify, suspend or
 * reject, always with a note; availability and location come only from the responder's own device.
 */
@Service
public class ResponderService {
    private final JdbcClient jdbc;
    private final AuditService audit;
    private final DispatchProperties props;
    private final Clock clock;

    public ResponderService(JdbcClient jdbc, AuditService audit, DispatchProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    /** Called by sign-up in the same transaction as the user row. */
    @Transactional
    public void createProfile(UUID userId, String phone, String city, String kind, String organisation, boolean hasVehicle) {
        boolean hospital = "HOSPITAL".equals(kind);
        if (hospital && (organisation == null || organisation.isBlank())) {
            throw ApiException.badRequest("ORGANISATION_REQUIRED", "Enter the hospital or ambulance service name");
        }
        jdbc.sql("""
                insert into responders (id, user_id, phone_e164, city, kind, organisation_name, has_vehicle, service_radius_km)
                values (:id, :u, :p, :c, :k, :o, :v, :r)
                """).param("id", UUID.randomUUID()).param("u", userId).param("p", phone).param("c", city.trim())
                .param("k", hospital ? "HOSPITAL" : "PERSON").param("o", hospital ? organisation.trim() : null)
                .param("v", hospital || hasVehicle).param("r", hospital ? 25 : 5).update();
    }

    @Transactional(readOnly = true)
    public ResponderProfile me(User user) {
        return profile(requireResponder(user).id());
    }

    @Transactional
    public ResponderProfile setAvailability(User user, AvailabilityRequest req) {
        Self me = requireResponder(user);
        if (req.available() && !"VERIFIED".equals(me.status())) {
            throw ApiException.conflict("NOT_VERIFIED", "You can go on duty once our team has verified your documents");
        }
        jdbc.sql("update responders set available = :a, updated_at = now(), version = version + 1 where id = :id")
                .param("a", req.available()).param("id", me.id()).update();
        audit.record(Entry.of(user.getId(), req.available() ? "RESPONDER_ON_DUTY" : "RESPONDER_OFF_DUTY", "responder", me.id(), null));
        return profile(me.id());
    }

    /** Stores the point the responder's own phone reported. Never estimated by us. */
    @Transactional
    public ResponderProfile setLocation(User user, LocationRequest req) {
        Self me = requireResponder(user);
        String gh = Geo.encode(req.latitude(), req.longitude(), 8);
        jdbc.sql("""
                update responders set latitude = :lat, longitude = :lng, geohash = :gh, location_accuracy_m = :acc,
                       location_updated_at = :at, updated_at = now(), version = version + 1 where id = :id
                """).param("lat", BigDecimal.valueOf(req.latitude())).param("lng", BigDecimal.valueOf(req.longitude()))
                .param("gh", gh).param("acc", req.accuracyM()).param("at", Timestamp.from(clock.instant()))
                .param("id", me.id()).update();
        return profile(me.id());
    }

    @Transactional
    public ResponderProfile setRadius(User user, RadiusRequest req) {
        Self me = requireResponder(user);
        jdbc.sql("update responders set service_radius_km = :r, updated_at = now(), version = version + 1 where id = :id")
                .param("r", BigDecimal.valueOf(req.serviceRadiusKm())).param("id", me.id()).update();
        return profile(me.id());
    }

    /** Whether they can drive someone to hospital. */
    @Transactional
    public ResponderProfile setVehicle(User user, VehicleRequest req) {
        Self me = requireResponder(user);
        jdbc.sql("update responders set has_vehicle = :v or kind = 'HOSPITAL', updated_at = now(), version = version + 1 where id = :id")
                .param("v", req.hasVehicle()).param("id", me.id()).update();
        return profile(me.id());
    }

    /**
     * Is this person already on an emergency or a welfare visit? Locks their row, so accepting one of
     * each at the same moment is decided one after the other (the two kinds live in different tables).
     */
    @Transactional
    public boolean lockAndCheckBusy(UUID responderId) {
        jdbc.sql("select id from responders where id = :id for update").param("id", responderId).query(UUID.class).single();
        return jdbc.sql("""
                select exists (select 1 from sos_offers where responder_id = :r and exclusive and status in ('ACCEPTED','ARRIVED','TO_HOSPITAL'))
                    or exists (select 1 from responder_assignments where responder_id = :r and status in ('ACCEPTED','ARRIVED'))
                """).param("r", responderId).query(Boolean.class).single();
    }

    // ---------- care team ----------

    @Transactional(readOnly = true)
    public List<ResponderAdminView> list(User staff) {
        if (!staff.getRole().isStaff()) throw ApiException.forbidden("Care team only");
        return jdbc.sql("""
                select r.id, u.full_name, u.email, r.phone_e164, r.city, r.verification_status, r.verification_note, v.full_name,
                       r.verified_at, r.available, r.location_updated_at, r.created_at,
                       (select count(*) from responder_assignments a where a.responder_id = r.id and a.status = 'COMPLETED')
                       + (select count(*) from sos_offers o where o.responder_id = r.id and o.status = 'COMPLETED'),
                       r.kind, r.organisation_name, r.has_vehicle
                from responders r join users u on u.id = r.user_id left join users v on v.id = r.verified_by
                where u.deleted_at is null
                order by case r.verification_status when 'PENDING' then 0 when 'VERIFIED' then 1 else 2 end, r.created_at
                """).query((rs, i) -> new ResponderAdminView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), ts(rs, 9), rs.getBoolean(10),
                ts(rs, 11), ts(rs, 12), rs.getLong(13),
                rs.getString(14), rs.getString(15), rs.getBoolean(16))).list();
    }

    @Transactional
    public ResponderAdminView verify(User staff, UUID responderId, VerifyRequest req) {
        if (!staff.hasPermission(StaffPermission.RESPONDER_VERIFY)) {
            throw ApiException.forbidden("Only care-team members allowed to verify responders can do this");
        }
        int n = jdbc.sql("""
                update responders set verification_status = :s, verification_note = :n, verified_by = :by, verified_at = now(),
                       available = case when :s = 'VERIFIED' then available else false end,
                       updated_at = now(), version = version + 1
                where id = :id and exists (select 1 from users u where u.id = user_id and u.deleted_at is null)
                """).param("s", req.status()).param("n", req.note().trim()).param("by", staff.getId()).param("id", responderId).update();
        if (n == 0) throw ApiException.notFound("Responder");
        audit.record(Entry.of(staff.getId(), "RESPONDER_" + req.status(), "responder", responderId, null)
                .withDetails(Map.of("note", req.note().trim())));
        return list(staff).stream().filter(v -> v.id().equals(responderId)).findFirst().orElseThrow();
    }

    // ---------- helpers ----------

    public record Self(UUID id, String status, String organisation) {}

    public Self requireResponder(User user) {
        if (user.getRole() != Role.RESPONDER) throw ApiException.forbidden("Responders only");
        return jdbc.sql("select id, verification_status, organisation_name from responders where user_id = :u").param("u", user.getId())
                .query((rs, i) -> new Self(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).optional()
                .orElseThrow(() -> ApiException.notFound("Responder profile"));
    }

    private ResponderProfile profile(UUID id) {
        Instant freshAfter = clock.instant().minus(Duration.ofHours(props.locationMaxAgeHours()));
        return jdbc.sql("""
                select r.id, u.full_name, r.phone_e164, r.city, r.verification_status, r.verification_note, r.service_radius_km,
                       r.available, r.latitude, r.longitude, r.location_accuracy_m, r.location_updated_at,
                       r.kind, r.organisation_name, r.has_vehicle
                from responders r join users u on u.id = r.user_id where r.id = :id
                """).param("id", id).query((rs, i) -> {
                    Instant at = ts(rs, 12);
                    BigDecimal lat = rs.getBigDecimal(9), lng = rs.getBigDecimal(10);
                    Integer acc = (Integer) rs.getObject(11);
                    return new ResponderProfile(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getBigDecimal(7).doubleValue(), rs.getBoolean(8),
                            lat == null ? null : lat.doubleValue(), lng == null ? null : lng.doubleValue(), acc, at,
                            at != null && ("HOSPITAL".equals(rs.getString(13)) || at.isAfter(freshAfter)),
                            rs.getString(13), rs.getString(14), rs.getBoolean(15));
                }).single();
    }

    static Instant ts(ResultSet rs, int i) throws SQLException {
        Timestamp t = rs.getTimestamp(i);
        return t == null ? null : t.toInstant();
    }
}
