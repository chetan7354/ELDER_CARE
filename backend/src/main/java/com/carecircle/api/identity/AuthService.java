package com.carecircle.api.identity;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.ClientInfo;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.identity.AuthDtos.LoginRequest;
import com.carecircle.api.identity.AuthDtos.MeResponse;
import com.carecircle.api.identity.AuthDtos.RegisterRequest;
import com.carecircle.api.identity.AuthDtos.RegisterResponderRequest;
import com.carecircle.api.dispatch.ResponderService;
import com.carecircle.api.identity.AuthDtos.TokenResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private static final String INVALID = "Invalid credentials";
    /** Pre-computed hash so login takes similar time whether or not the account exists. */
    private final String dummyHash;

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final SecurityProperties props;
    private final ResponderService responders;
    private final Clock clock;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder encoder,
                       TokenService tokens, AuditService audit, RateLimiter rateLimiter,
                       SecurityProperties props, ResponderService responders, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.tokens = tokens;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.responders = responders;
        this.clock = clock;
        this.dummyHash = encoder.encode("not-a-real-password-" + UUID.randomUUID());
    }

    /** Self-registration creates FAMILY accounts only. Staff accounts are created by admins. */
    @Transactional
    public TokenResponse register(RegisterRequest req) {
        rateLimiter.check("register:ip:" + ClientInfo.ip(), props.registrationsPerIpPerHour(), 3600);
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        PasswordPolicy.check(req.password(), req.fullName(), email.split("@")[0]);
        if (users.findActiveByEmail(email).isPresent()
                || (req.phone() != null && users.findActiveByPhone(req.phone()).isPresent())) {
            throw ApiException.conflict("ACCOUNT_EXISTS", "An account with this email or phone already exists");
        }
        User u = new User(email, req.phone(), encoder.encode(req.password()), req.fullName().trim(), Role.FAMILY);
        if (req.preferredLanguage() != null) u.setPreferredLanguage(req.preferredLanguage());
        users.saveAndFlush(u);
        audit.record(Entry.of(u.getId(), "USER_REGISTERED", "user", u.getId(), null));
        return issue(u, UUID.randomUUID());
    }

    /**
     * Responder sign-up. The account starts PENDING: it can see its own profile but is never offered a
     * visit until a care-team member with RESPONDER_VERIFY has checked identity and verified it.
     */
    @Transactional
    public TokenResponse registerResponder(RegisterResponderRequest req) {
        rateLimiter.check("register:ip:" + ClientInfo.ip(), props.registrationsPerIpPerHour(), 3600);
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        PasswordPolicy.check(req.password(), req.fullName(), email.split("@")[0]);
        if (users.findActiveByEmail(email).isPresent() || users.findActiveByPhone(req.phone()).isPresent()) {
            throw ApiException.conflict("ACCOUNT_EXISTS", "An account with this email or phone already exists");
        }
        User u = new User(email, req.phone(), encoder.encode(req.password()), req.fullName().trim(), Role.RESPONDER);
        users.saveAndFlush(u);
        responders.createProfile(u.getId(), req.phone(), req.city(), req.kind(), req.organisationName(), Boolean.TRUE.equals(req.hasVehicle()));
        audit.record(Entry.of(u.getId(), "RESPONDER_REGISTERED", "user", u.getId(), null));
        return issue(u, UUID.randomUUID());
    }

    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse login(LoginRequest req) {
        String identifier = req.identifier().trim();
        rateLimiter.check("login:ip:" + ClientInfo.ip(), 20, 60);
        rateLimiter.check("login:id:" + identifier.toLowerCase(Locale.ROOT), 10, 300);

        Optional<User> found = identifier.startsWith("+")
                ? users.findActiveByPhone(identifier)
                : users.findActiveByEmail(identifier);
        Instant now = clock.instant();
        if (found.isEmpty()) {
            encoder.matches(req.password(), dummyHash);
            audit.recordIndependently(new Entry(null, "LOGIN_FAILED", "user", null, null, null, Map.of("reason", "unknown_account")));
            throw ApiException.unauthorized(INVALID);
        }
        User u = found.get();
        if (u.isLocked(now)) {
            audit.recordIndependently(Entry.of(u.getId(), "LOGIN_BLOCKED_LOCKED", "user", u.getId(), null));
            throw new ApiException(org.springframework.http.HttpStatus.LOCKED, "ACCOUNT_LOCKED",
                    "Too many failed attempts. Try again later.");
        }
        if (u.getPasswordHash() == null || !encoder.matches(req.password(), u.getPasswordHash())) {
            users.recordFailedLogin(u.getId(), props.maxFailedLogins(),
                    now.plusSeconds(props.lockoutMinutes() * 60));
            audit.recordIndependently(Entry.of(u.getId(), "LOGIN_FAILED", "user", u.getId(), null)
                    .withDetails(Map.of("reason", "bad_password")));
            throw ApiException.unauthorized(INVALID);
        }
        if (!u.isActive()) {
            audit.recordIndependently(Entry.of(u.getId(), "LOGIN_BLOCKED_INACTIVE", "user", u.getId(), null));
            throw ApiException.unauthorized(INVALID);
        }
        users.recordSuccessfulLogin(u.getId(), now);
        audit.record(Entry.of(u.getId(), "LOGIN_SUCCEEDED", "user", u.getId(), null));
        return issue(u, UUID.randomUUID());
    }

    /**
     * Two requests from one browser can carry the same refresh token when the access token has just expired
     * (a page that loads several things, or two tabs). Within this window that is normal, not theft.
     */
    static final Duration ROTATION_GRACE = Duration.ofSeconds(20);

    /**
     * Rotates the refresh token. Presenting a token that was rotated longer than {@link #ROTATION_GRACE} ago
     * means it was copied: the whole chain is revoked and the user must sign in again.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse refresh(String presented) {
        rateLimiter.check("refresh:ip:" + ClientInfo.ip(), 60, 60);
        Instant now = clock.instant();
        RefreshToken t = refreshTokens.findForUpdate(TokenHasher.hash(presented))
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));
        if (t.getRevokedAt() != null && t.getReplacedBy() != null) {
            if (rotatedJustNow(t, now)) {
                User u = users.findById(t.getUserId()).filter(User::isActive)
                        .orElseThrow(() -> ApiException.unauthorized("Account is not active"));
                return issue(u, t.getFamilyId());
            }
            // A rotated token was presented again: someone holds a copy.
            refreshTokens.revokeFamily(t.getFamilyId(), now);
            audit.record(Entry.of(t.getUserId(), "REFRESH_TOKEN_REUSE_DETECTED", "user", t.getUserId(), null));
            throw ApiException.unauthorized("Session expired. Please sign in again.");
        }
        if (!t.isUsable(now)) {
            throw ApiException.unauthorized("Session expired. Please sign in again.");
        }
        User u = users.findById(t.getUserId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("Account is not active"));
        TokenResponse resp = issue(u, t.getFamilyId());
        RefreshToken replacement = refreshTokens.findForUpdate(TokenHasher.hash(resp.refreshToken())).orElseThrow();
        t.revoke(now, replacement.getId());
        refreshTokens.save(t);
        return resp;
    }

    /** The lock on the replacement makes a logout at the same moment wait, so it also ends the token issued here. */
    private boolean rotatedJustNow(RefreshToken t, Instant now) {
        return t.getRevokedAt().plus(ROTATION_GRACE).isAfter(now)
                && refreshTokens.findByIdForUpdate(t.getReplacedBy()).filter(r -> r.isUsable(now)).isPresent();
    }

    @Transactional
    public void logout(String presented) {
        refreshTokens.findForUpdate(TokenHasher.hash(presented)).ifPresent(t -> {
            refreshTokens.revokeFamily(t.getFamilyId(), clock.instant());
            audit.record(Entry.of(t.getUserId(), "LOGOUT", "user", t.getUserId(), null));
        });
    }

    private TokenResponse issue(User u, UUID familyId) {
        Instant now = clock.instant();
        String raw = TokenHasher.newToken();
        Instant refreshExp = now.plus(props.refreshTokenDays(), ChronoUnit.DAYS);
        refreshTokens.saveAndFlush(new RefreshToken(u.getId(), TokenHasher.hash(raw), familyId, refreshExp,
                ClientInfo.ip(), ClientInfo.userAgent()));
        TokenService.AccessToken access = tokens.issueAccessToken(u);
        return new TokenResponse(access.value(), access.expiresAt(), raw, refreshExp, MeResponse.of(u));
    }
}
