package com.carecircle.api.admin;

import com.carecircle.api.identity.PasswordPolicy;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import com.carecircle.api.identity.UserRepository;
import java.util.Locale;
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
 */
@Component
public class BootstrapAdmin implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;

    public BootstrapAdmin(UserRepository users, PasswordEncoder encoder,
                          @Value("${app.bootstrap-admin.email:}") String email,
                          @Value("${app.bootstrap-admin.password:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.email = email;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank() || users.existsByRole(Role.ADMIN)) return;
        PasswordPolicy.check(password);
        User admin = new User(email.trim().toLowerCase(Locale.ROOT), null, encoder.encode(password), "Administrator", Role.ADMIN);
        admin.setPermissions(Set.of(StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY));
        users.save(admin);
        log.warn("Bootstrap administrator created for {}. Remove APP_BOOTSTRAP_ADMIN_* variables now.", admin.getEmail());
    }
}
