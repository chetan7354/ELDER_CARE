package com.carecircle.api.identity;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.ClientInfo;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.notifications.EmailSender;
import com.carecircle.api.notifications.NotificationProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Forgot password by email.
 *
 * <ul>
 *   <li>The request always gets the same answer, whether or not the account exists (no account discovery).</li>
 *   <li>The email is sent off the request thread, so response time does not reveal whether an account exists.
 *       The raw token is never written to the database or the job queue: if a send fails, the person asks again.</li>
 *   <li>Tokens are random 256-bit values, stored hashed, valid for {@link #TTL}, single use; a new request retires
 *       older ones. A successful reset signs out every session and clears any lockout.</li>
 * </ul>
 */
@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    public static final Duration TTL = Duration.ofMinutes(30);

    private final JdbcClient jdbc;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final EmailSender email;
    private final NotificationProperties notificationProps;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final Clock clock;
    private final ExecutorService mailer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "password-reset-mail");
        t.setDaemon(true);
        return t;
    });

    public PasswordResetService(JdbcClient jdbc, UserRepository users, RefreshTokenRepository refreshTokens,
                                PasswordEncoder encoder, EmailSender email, NotificationProperties notificationProps,
                                RateLimiter rateLimiter, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.email = email;
        this.notificationProps = notificationProps;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.clock = clock;
    }

    /** Whether reset emails can be sent at all. Not account-specific, so safe to show publicly. */
    public boolean emailAvailable() {
        return email.isConfigured();
    }

    @Transactional
    public void request(String rawEmail) {
        String addr = rawEmail.trim().toLowerCase(Locale.ROOT);
        rateLimiter.check("pwreset:ip:" + ClientInfo.ip(), 10, 3600);
        rateLimiter.check("pwreset:email:" + addr, 3, 3600);
        Optional<User> found = users.findActiveByEmail(addr).filter(User::isActive);
        if (found.isEmpty()) {
            audit.recordIndependently(new Entry(null, "PASSWORD_RESET_REQUESTED", "user", null, null, null,
                    java.util.Map.of("result", "unknown_account")));
            return;
        }
        User u = found.get();
        if (!email.isConfigured()) {
            audit.record(Entry.of(u.getId(), "PASSWORD_RESET_REQUESTED", "user", u.getId(), null)
                    .withDetails(java.util.Map.of("result", "email_not_configured")));
            return;
        }
        Instant now = clock.instant();
        jdbc.sql("update password_reset_tokens set retired_at = :now where user_id = :u and used_at is null and retired_at is null")
                .param("now", Timestamp.from(now)).param("u", u.getId()).update();
        String raw = TokenHasher.newToken();
        jdbc.sql("""
                insert into password_reset_tokens (id, user_id, token_hash, expires_at, requested_ip)
                values (:id, :u, :h, :exp, :ip)
                """).param("id", UUID.randomUUID()).param("u", u.getId()).param("h", TokenHasher.hash(raw))
                .param("exp", Timestamp.from(now.plus(TTL))).param("ip", ClientInfo.ip()).update();
        audit.record(Entry.of(u.getId(), "PASSWORD_RESET_REQUESTED", "user", u.getId(), null)
                .withDetails(java.util.Map.of("result", "email_queued")));

        String link = notificationProps.webBaseUrl().replaceAll("/+$", "") + "/reset-password#token=" + raw;
        String to = u.getEmail(), name = u.getFullName();
        Runnable send = () -> {
            try {
                email.send(to, "Reset your CareCircle password", """
                        Namaste %s,

                        Someone (hopefully you) asked to reset the password for your CareCircle account.
                        Open this link within 30 minutes to choose a new password:

                        %s

                        If you didn't ask for this, ignore this email; your password stays the same.
                        """.formatted(name, link));
            } catch (Exception e) {
                log.warn("Password reset email failed: {}", e.getMessage());
            }
        };
        // Send only after the token is committed, so the link always works when it arrives.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { mailer.execute(send); }
            });
        } else {
            mailer.execute(send);
        }
    }

    @Transactional
    public void reset(String rawToken, String newPassword) {
        rateLimiter.check("pwreset-confirm:ip:" + ClientInfo.ip(), 20, 3600);
        Instant now = clock.instant();
        record Tok(UUID id, UUID userId, Instant expiresAt, Instant usedAt, Instant retiredAt) {}
        Tok t = jdbc.sql("""
                select id, user_id, expires_at, used_at, retired_at from password_reset_tokens where token_hash = :h for update
                """).param("h", TokenHasher.hash(rawToken))
                .query((rs, i) -> new Tok(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getTimestamp(3).toInstant(), ts(rs.getTimestamp(4)), ts(rs.getTimestamp(5))))
                .optional().orElse(null);
        if (t == null || t.usedAt() != null || t.retiredAt() != null || !t.expiresAt().isAfter(now)) {
            throw ApiException.badRequest("RESET_LINK_INVALID",
                    "This reset link has expired or was already used. Please ask for a new one.");
        }
        User u = users.findById(t.userId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.badRequest("RESET_LINK_INVALID",
                        "This reset link has expired or was already used. Please ask for a new one."));
        PasswordPolicy.check(newPassword, u.getFullName(), u.getEmail() == null ? null : u.getEmail().split("@")[0]);
        u.resetPassword(encoder.encode(newPassword));
        users.saveAndFlush(u);
        jdbc.sql("update password_reset_tokens set used_at = :now where id = :id")
                .param("now", Timestamp.from(now)).param("id", t.id()).update();
        int revoked = refreshTokens.revokeAllForUser(u.getId(), now);
        audit.record(Entry.of(u.getId(), "PASSWORD_RESET_COMPLETED", "user", u.getId(), null)
                .withDetails(java.util.Map.of("sessionsRevoked", revoked)));
    }

    private static Instant ts(Timestamp t) { return t == null ? null : t.toInstant(); }
}
