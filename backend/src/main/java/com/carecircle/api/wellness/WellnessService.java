package com.carecircle.api.wellness;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.dialogue.SafetyRules;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import com.carecircle.api.wellness.WellnessDtos.*;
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
 * A person's own mood check-ins. Every query is limited to the signed-in user: there is no way to ask for
 * someone else's, for family, care team or owner. Nothing here diagnoses, and nobody is told what was
 * written; a worrying note only changes which help the writer is shown.
 */
@Service
public class WellnessService {
    public static final String NOTICE_VERSION = "2026-12";
    private static final int MAX_DAYS = 90;

    private final JdbcClient jdbc;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public WellnessService(JdbcClient jdbc, AuditService audit, RateLimiter rateLimiter, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WellnessView view(User user, int days) {
        requireFamily(user);
        Optional<Instant> consent = consentedAt(user);
        if (consent.isEmpty()) return new WellnessView(false, null, List.of());
        Instant since = clock.instant().minus(Duration.ofDays(Math.clamp(days, 1, MAX_DAYS)));
        List<MoodView> moods = jdbc.sql("""
                select id, mood, note, created_at from mood_entries where user_id = :u and created_at >= :since
                order by created_at desc, id
                """).param("u", user.getId()).param("since", Timestamp.from(since))
                .query((rs, i) -> new MoodView(rs.getObject(1, UUID.class), Mood.valueOf(rs.getString(2)), rs.getString(3),
                        rs.getTimestamp(4).toInstant())).list();
        return new WellnessView(true, consent.get(), moods);
    }

    @Transactional
    public void agree(User user, ConsentRequest req) {
        requireFamily(user);
        int added = jdbc.sql("""
                insert into wellness_consents (user_id, notice_version, adult_confirmed, granted_at) values (:u, :v, true, :now)
                on conflict (user_id) do nothing
                """).param("u", user.getId()).param("v", req.noticeVersion()).param("now", Timestamp.from(clock.instant())).update();
        if (added == 1) {
            audit.record(Entry.of(user.getId(), "WELLNESS_CONSENT_GRANTED", "user", user.getId(), null)
                    .withDetails(Map.of("noticeVersion", req.noticeVersion())));
        }
    }

    /** Withdrawing is one step, like agreeing, and erases what was kept. */
    @Transactional
    public void withdrawAndErase(User user) {
        requireFamily(user);
        int removed = jdbc.sql("delete from wellness_consents where user_id = :u").param("u", user.getId()).update();
        if (removed == 1) audit.record(Entry.of(user.getId(), "WELLNESS_CONSENT_WITHDRAWN", "user", user.getId(), null));
    }

    @Transactional
    public MoodSaved addMood(User user, MoodRequest req) {
        requireFamily(user);
        rateLimiter.check("mood:" + user.getId(), 30, 3600);
        // The lock makes a withdrawal at the same moment wait, so no entry can outlive the consent.
        jdbc.sql("select user_id from wellness_consents where user_id = :u for share").param("u", user.getId()).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.conflict("CONSENT_NEEDED", "Please read and accept the privacy note first"));
        String note = req.note() == null || req.note().isBlank() ? null : req.note().trim();
        MoodView entry = new MoodView(UUID.randomUUID(), req.mood(), note, clock.instant());
        jdbc.sql("insert into mood_entries (id, user_id, mood, note, created_at) values (:id, :u, :m, :n, :at)")
                .param("id", entry.id()).param("u", user.getId()).param("m", entry.mood().name()).param("n", note)
                .param("at", Timestamp.from(entry.createdAt())).update();
        return new MoodSaved(entry, supportFor(note));
    }

    @Transactional
    public void deleteMood(User user, UUID id) {
        requireFamily(user);
        int n = jdbc.sql("delete from mood_entries where id = :id and user_id = :u").param("id", id).param("u", user.getId()).update();
        if (n == 0) throw ApiException.notFound("Mood entry");
    }

    private static Support supportFor(String note) {
        SafetyRules.Result r = SafetyRules.check(note);
        if (!r.selfHarm().isEmpty()) return Support.CRISIS;
        return r.level() == SafetyRules.Level.EMERGENCY ? Support.EMERGENCY : null;
    }

    private Optional<Instant> consentedAt(User user) {
        return jdbc.sql("select granted_at from wellness_consents where user_id = :u").param("u", user.getId())
                .query((rs, i) -> rs.getTimestamp(1).toInstant()).optional();
    }

    private static void requireFamily(User user) {
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("This is available on family accounts only");
    }
}
