package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carecircle.api.admin.BootstrapAdmin;
import com.carecircle.api.audit.AuditService;
import com.carecircle.api.identity.RefreshTokenRepository;
import com.carecircle.api.identity.Role;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

/** Operator recovery when the first admin's password was mistyped or pasted with a line break. */
class AdminRecoveryIntegrationTest extends IntegrationTestBase {
    @Autowired RefreshTokenRepository refreshTokens;
    @Autowired AuditService audit;
    @Autowired TransactionTemplate tx;

    private BootstrapAdmin bootstrap(String email, String password, boolean reset) {
        return new BootstrapAdmin(users, encoder, email, password, reset, refreshTokens, audit, clock);
    }

    private void run(BootstrapAdmin b) {
        tx.executeWithoutResult(s -> b.run(null));
    }

    private int loginStatus(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", email, "password", password))))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void trailingLineBreakFromAPastedPasswordIsIgnored() throws Exception {
        run(bootstrap("owner@care.test", "Owner-Strong-Pass-731\n", false));
        assertThat(loginStatus("owner@care.test", "Owner-Strong-Pass-731")).isEqualTo(200);
    }

    @Test
    void resetGivesTheAdminANewPasswordClearsLockoutAndEndsSessions() throws Exception {
        run(bootstrap("owner@care.test", "First-Typo-Pass-111", false));
        Session old = login("owner@care.test", "First-Typo-Pass-111");
        for (int i = 0; i < 5; i++) loginStatus("owner@care.test", "wrong-password-xx");   // now locked
        rateLimiter.reset();

        run(bootstrap("Owner@Care.test", "Second-Good-Pass-222", true));

        assertThat(loginStatus("owner@care.test", "Second-Good-Pass-222")).isEqualTo(200);
        assertThat(loginStatus("owner@care.test", "First-Typo-Pass-111")).isEqualTo(401);
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", old.refreshToken()))))
                .andExpect(status().isUnauthorized());
        assertThat(auditCount("ADMIN_PASSWORD_RESET_BY_OPERATOR")).isEqualTo(1);
    }

    @Test
    void resetNeverTouchesNonAdminsOrCreatesAccounts() throws Exception {
        registerFamily("Priya", "priya@example.com");
        run(bootstrap("priya@example.com", "Hijack-Attempt-333", true));
        assertThat(loginStatus("priya@example.com", PASSWORD)).isEqualTo(200);
        assertThat(users.existsByRole(Role.ADMIN)).isFalse();
        assertThat(auditCount("ADMIN_PASSWORD_RESET_BY_OPERATOR")).isZero();
    }
}
