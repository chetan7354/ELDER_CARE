package com.carecircle.api.admin;

import com.carecircle.api.admin.AdminDtos.CreateStaffRequest;
import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.AuthDtos.MeResponse;
import com.carecircle.api.identity.PasswordPolicy;
import com.carecircle.api.identity.RefreshTokenRepository;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import com.carecircle.api.identity.UserRepository;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final Clock clock;
    private final AccountDeletionService accounts;

    public AdminService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder encoder,
                        AuditService audit, Clock clock, AccountDeletionService accounts) {
        this.accounts = accounts;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public MeResponse createStaff(User admin, CreateStaffRequest req) {
        requireAdmin(admin);
        if (!req.role().isStaff()) {
            throw ApiException.badRequest("NOT_A_STAFF_ROLE", "Only OPS_AGENT or ADMIN accounts can be created here");
        }
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        PasswordPolicy.check(req.password(), req.fullName(), email.split("@")[0]);
        if (users.findActiveByEmail(email).isPresent()) {
            throw ApiException.conflict("ACCOUNT_EXISTS", "An account with this email already exists");
        }
        User u = new User(email, req.phone(), encoder.encode(req.password()), req.fullName().trim(), req.role());
        u.setPermissions(req.permissions() == null ? Set.of() : req.permissions());
        users.saveAndFlush(u);
        audit.record(Entry.of(admin.getId(), "STAFF_CREATED", "user", u.getId(), null)
                .withDetails(Map.of("role", req.role().name(), "permissions", u.permissions().toString())));
        return MeResponse.of(u);
    }

    @Transactional
    public MeResponse setStatus(User admin, UUID userId, String status, String reason) {
        requireAdmin(admin);
        if (admin.getId().equals(userId)) {
            throw ApiException.badRequest("CANNOT_CHANGE_SELF", "You cannot change your own status");
        }
        User u = users.findById(userId).filter(x -> !x.isDeleted()).orElseThrow(() -> ApiException.notFound("User"));
        if ("SUSPENDED".equals(status)) {
            var live = accounts.liveWork(userId);
            if (!live.isEmpty()) throw ApiException.conflict("ACCOUNT_IN_USE", live.getFirst().text());
        }
        u.setStatus(status);
        users.saveAndFlush(u);
        if ("SUSPENDED".equals(status)) refreshTokens.revokeAllForUser(userId, clock.instant());
        audit.record(Entry.of(admin.getId(), "USER_STATUS_CHANGED", "user", userId, null)
                .withDetails(Map.of("status", status, "reason", reason)));
        return MeResponse.of(u);
    }

    @Transactional
    public MeResponse setPermissions(User admin, UUID userId, Set<StaffPermission> perms) {
        requireAdmin(admin);
        User u = users.findById(userId).filter(x -> !x.isDeleted()).orElseThrow(() -> ApiException.notFound("User"));
        if (!u.getRole().isStaff()) {
            throw ApiException.badRequest("NOT_STAFF", "Permissions apply to staff accounts only");
        }
        u.setPermissions(perms);
        users.saveAndFlush(u);
        audit.record(Entry.of(admin.getId(), "STAFF_PERMISSIONS_CHANGED", "user", userId, null)
                .withDetails(Map.of("permissions", perms.toString())));
        return MeResponse.of(u);
    }

    private static void requireAdmin(User u) {
        if (u.getRole() != Role.ADMIN) throw ApiException.forbidden("Administrator only");
    }
}
