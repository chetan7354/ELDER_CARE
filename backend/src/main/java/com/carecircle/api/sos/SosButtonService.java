package com.carecircle.api.sos;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfile;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.ClientInfo;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.identity.TokenHasher;
import com.carecircle.api.identity.User;
import com.carecircle.api.sos.SosDtos.*;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The parent's own button: a private link the family opens once on the parent's phone. No account and no
 * password to remember in an emergency. The link can only ask for help for that one person and show that
 * request; it opens no other data. The family can replace or switch it off at any time.
 */
@Service
public class SosButtonService {
    private final JdbcClient jdbc;
    private final SosService sos;
    private final AccessPolicy access;
    private final ElderlyProfileRepository seniors;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public SosButtonService(JdbcClient jdbc, SosService sos, AccessPolicy access, ElderlyProfileRepository seniors,
                            AuditService audit, RateLimiter rateLimiter, Clock clock) {
        this.jdbc = jdbc;
        this.sos = sos;
        this.access = access;
        this.seniors = seniors;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Transactional
    public ButtonStatus status(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.VIEW);
        return jdbc.sql("select created_at, last_opened_at from sos_buttons where elderly_profile_id = :s and revoked_at is null")
                .param("s", seniorId).query((rs, i) -> new ButtonStatus(true, SosService.ts(rs, 1), SosService.ts(rs, 2)))
                .optional().orElse(new ButtonStatus(false, null, null));
    }

    /** Makes a new link; an older one stops working. */
    @Transactional
    public ButtonCreated create(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.EDIT_PROFILE);
        switchOff(seniorId);
        String token = TokenHasher.newToken();
        jdbc.sql("insert into sos_buttons (id, elderly_profile_id, token_hash, created_by) values (:id, :s, :h, :u)")
                .param("id", UUID.randomUUID()).param("s", seniorId).param("h", TokenHasher.hash(token)).param("u", user.getId()).update();
        audit.record(Entry.of(user.getId(), "SOS_BUTTON_CREATED", "elderly_profile", seniorId, seniorId));
        return new ButtonCreated(token);
    }

    @Transactional
    public void revoke(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.EDIT_PROFILE);
        switchOff(seniorId);
        audit.record(Entry.of(user.getId(), "SOS_BUTTON_REVOKED", "elderly_profile", seniorId, seniorId));
    }

    private void switchOff(UUID seniorId) {
        jdbc.sql("update sos_buttons set revoked_at = now() where elderly_profile_id = :s and revoked_at is null").param("s", seniorId).update();
    }

    @Transactional
    public ButtonView view(String token) { return view(senior(token)); }

    @Transactional
    public ButtonView start(ButtonStartRequest req) {
        ElderlyProfile s = senior(req.token());
        sos.startForSenior(s, "SENIOR_BUTTON", null, req.need(), SosService.Point.of(req.latitude(), req.longitude(), req.accuracyM()));
        return view(s);
    }

    @Transactional
    public ButtonView cancel(String token) {
        ElderlyProfile s = senior(token);
        sos.openForSenior(s.getId()).ifPresent(id -> sos.cancel(sos.lock(id), null));
        return view(s);
    }

    @Transactional
    public ButtonView findAnother(String token) {
        ElderlyProfile s = senior(token);
        UUID id = sos.openForSenior(s.getId()).orElseThrow(() -> ApiException.notFound("Request"));
        sos.findAnother(sos.lock(id), null);
        return view(s);
    }

    private ButtonView view(ElderlyProfile s) {
        Optional<UUID> latest = jdbc.sql("""
                select id from sos_requests where elderly_profile_id = :s and (ended_at is null or ended_at > :since)
                order by created_at desc limit 1
                """).param("s", s.getId()).param("since", Timestamp.from(clock.instant().minus(Duration.ofMinutes(10)))).query(UUID.class).optional();
        return new ButtonView(s.getPreferredName() + (s.getHonorific() == null ? "" : " " + s.getHonorific()), latest.map(sos::view).orElse(null));
    }

    private ElderlyProfile senior(String token) {
        Optional<UUID> id = jdbc.sql("""
                update sos_buttons set last_opened_at = now() where token_hash = :h and revoked_at is null returning elderly_profile_id
                """).param("h", TokenHasher.hash(token)).query(UUID.class).optional();
        return id.flatMap(seniors::findLive).orElseThrow(() -> {
            rateLimiter.check("sos-button-bad:" + ClientInfo.ip(), 30, 60);
            return new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "BUTTON_OFF",
                    "This emergency button is switched off. Ask your family for a new link. In an emergency call 112.");
        });
    }
}
