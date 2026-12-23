package com.carecircle.api.admin;

import com.carecircle.api.audit.AuditService;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first administrator from APP_BOOTSTRAP_ADMIN_EMAIL / APP_BOOTSTRAP_ADMIN_PASSWORD
 * only if no admin exists yet. Remove the variables after first boot.
 *
 * Recovery: with APP_BOOTSTRAP_ADMIN_RESET_PASSWORD=true, an existing ADMIN with that email gets the
 * given password, its lockout is cleared and all its sessions are revoked (audited). Anyone who can set
 * server environment variables already controls the server, so this adds no new access. Turn it off
 * again after one restart.
 */
@Component
public class BootstrapAdmin implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;
    private final boolean resetPassword;
    private final RefreshTokenRepository refreshTokens;
    private final AuditService audit;
    private final Clock clock;

    public BootstrapAdmin(UserRepository users, PasswordEncoder encoder,
                          @Value("${app.bootstrap-admin.email:}") String email,
                          @Value("${app.bootstrap-admin.password:}") String password,
                          @Value("${app.bootstrap-admin.reset-password:false}") boolean resetPassword,
                          RefreshTokenRepository refreshTokens, AuditService audit, Clock clock) {
        this.users = users;
        this.encoder = encoder;
        this.email = email;
        // Values pasted into hosting dashboards often carry a trailing line break; it is never intended.
        this.password = password.replaceAll("[\\r\\n]+$", "");
        this.resetPassword = resetPassword;
        this.refreshTokens = refreshTokens;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) return;
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (resetPassword) {
            reset(normalized);
            return;
        }
        if (users.existsByRole(Role.ADMIN)) return;
        PasswordPolicy.check(password);
        User admin = new User(email.trim().toLowerCase(Locale.ROOT), null, encoder.encode(password), "Administrator", Role.ADMIN);
        admin.setPermissions(Set.of(StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY));
        users.save(admin);
        log.warn("Bootstrap administrator created for {}. Remove APP_BOOTSTRAP_ADMIN_* variables now.", admin.getEmail());
    }

    private void reset(String normalizedEmail) {
        User admin = users.findActiveByEmail(normalizedEmail).filter(u -> u.getRole() == Role.ADMIN).orElse(null);
        if (admin == null) {
            log.warn("APP_BOOTSTRAP_ADMIN_RESET_PASSWORD is on but no active ADMIN has the email {}; nothing changed.", normalizedEmail);
            return;
        }
        PasswordPolicy.check(password);
        admin.resetPassword(encoder.encode(password));
        users.save(admin);
        refreshTokens.revokeAllForUser(admin.getId(), clock.instant());
        audit.recordSystem(new AuditService.Entry(admin.getId(), "ADMIN_PASSWORD_RESET_BY_OPERATOR", "user",
                admin.getId().toString(), null, null, Map.of("via", "APP_BOOTSTRAP_ADMIN_RESET_PASSWORD")));
        log.warn("Administrator password reset for {}. Set APP_BOOTSTRAP_ADMIN_RESET_PASSWORD back to false now.", normalizedEmail);
    }
}
