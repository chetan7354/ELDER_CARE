package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class AuthIntegrationTest extends IntegrationTestBase {

    @Test
    void registerThenMeReturnsFamilyAccount() throws Exception {
        Session s = registerFamily("Priya Sharma", "priya@example.com");
        perform(s, get("/api/v1/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("priya@example.com"))
                .andExpect(jsonPath("$.role").value("FAMILY"));
        assertThat(auditCount("USER_REGISTERED")).isEqualTo(1);
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        registerFamily("Priya", "priya@example.com");
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fullName", "X", "email", "PRIYA@example.com", "password", PASSWORD))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_EXISTS"));
    }

    @Test
    void weakPasswordIsRejected() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fullName", "Priya", "email", "p@example.com", "password", "password123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
    }

    @Test
    void unknownJsonFieldsAreRejected() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fullName", "Priya", "email", "p@example.com",
                                "password", PASSWORD, "role", "ADMIN"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void cannotSelfRegisterAsStaffEvenIfDtoIgnoredRole() throws Exception {
        Session s = registerFamily("Priya", "priya@example.com");
        assertThat(users.findById(s.userId()).orElseThrow().getRole()).isEqualTo(Role.FAMILY);
        perform(s, get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
    }

    @Test
    void wrongPasswordGivesGenericErrorAndLocksAfterFiveFailures() throws Exception {
        registerFamily("Priya", "priya@example.com");
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("identifier", "priya@example.com", "password", "wrong-password-1"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid credentials"));
        }
        // Even the right password is refused while locked.
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", "priya@example.com", "password", PASSWORD))))
                .andExpect(status().isLocked());
        assertThat(auditCount("LOGIN_FAILED")).isEqualTo(5);
    }

    /**
     * Sign-ins queued while the free server wakes up arrive together. They used to update the same
     * user row with optimistic locking, so all but one failed at commit with a 500.
     */
    @Test
    void simultaneousSignInsNeverFailWithServerError() throws Exception {
        registerFamily("Asha", "asha@example.com");
        int n = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String password = i % 2 == 0 ? PASSWORD : "wrong-password-1";
                Callable<Integer> attempt = () -> {
                    start.await();
                    return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                                    .content(json.writeValueAsString(Map.of("identifier", "asha@example.com", "password", password))))
                            .andReturn().getResponse().getStatus();
                };
                results.add(pool.submit(attempt));
            }
            start.countDown();
            int ok = 0;
            for (Future<Integer> f : results) {
                int status = f.get();
                assertThat(status).isIn(200, 401);
                if (status == 200) ok++;
            }
            assertThat(ok).isEqualTo(n / 2);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from users where email = 'asha@example.com' and locked_until is null",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void unknownAccountGivesSameErrorAsWrongPassword() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", "nobody@example.com", "password", PASSWORD))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid credentials"));
    }

    @Test
    void refreshRotatesAndReuseRevokesTheWholeChain() throws Exception {
        Session s = registerFamily("Priya", "priya@example.com");
        String first = s.refreshToken();
        String body = mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", first))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = com.jayway.jsonpath.JsonPath.read(body, "$.refreshToken");
        assertThat(second).isNotEqualTo(first);

        // Replaying the old token once the grace window is over = theft signal.
        clock.advance(java.time.Duration.ofSeconds(21));
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", first))))
                .andExpect(status().isUnauthorized());
        // The legitimate newer token is now revoked too.
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", second))))
                .andExpect(status().isUnauthorized());
        assertThat(auditCount("REFRESH_TOKEN_REUSE_DETECTED")).isEqualTo(1);
    }

    @Test
    void requestsThatRenewTogetherAllSucceedAndKeepTheSession() throws Exception {
        String first = registerFamily("Priya", "priya@example.com").refreshToken();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        java.util.List<org.springframework.mock.web.MockHttpServletResponse> all = new java.util.ArrayList<>();
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            var waiting = new java.util.ArrayList<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>>();
            for (int i = 0; i < 3; i++) waiting.add(pool.submit(() -> { start.await(); return refresh(first); }));
            start.countDown();
            for (var f : waiting) all.add(f.get());
        } finally {
            pool.shutdownNow();
        }
        assertThat(all).allMatch(r -> r.getStatus() == 200);
        // Whichever answer the browser kept, that session still works.
        for (var r : all) {
            assertThat(refresh(com.jayway.jsonpath.JsonPath.read(r.getContentAsString(), "$.refreshToken")).getStatus()).isEqualTo(200);
        }
        assertThat(auditCount("REFRESH_TOKEN_REUSE_DETECTED")).isZero();
    }

    @Test
    void graceWindowDoesNotReviveASignedOutSession() throws Exception {
        String first = registerFamily("Priya", "priya@example.com").refreshToken();
        String second = com.jayway.jsonpath.JsonPath.read(refresh(first).getContentAsString(), "$.refreshToken");
        mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("refreshToken", second)))).andExpect(status().isNoContent());
        assertThat(refresh(first).getStatus()).isEqualTo(401);
    }

    private org.springframework.mock.web.MockHttpServletResponse refresh(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("refreshToken", token)))).andReturn().getResponse();
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        Session s = registerFamily("Priya", "priya@example.com");
        mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", s.refreshToken()))))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", s.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestsWithoutOrWithForgedTokenAreRejected() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.bad"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void suspendedUserIsCutOffImmediatelyEvenWithValidAccessToken() throws Exception {
        Session family = registerFamily("Priya", "priya@example.com");
        Session admin = staff(Role.ADMIN);
        perform(admin, patch("/api/v1/admin/users/" + family.userId() + "/status"),
                Map.of("status", "SUSPENDED", "reason", "Fraud report"))
                .andExpect(status().isOk());
        perform(family, get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", family.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginIsRateLimitedPerIdentifier() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("identifier", "x@example.com", "password", "whatever-pass"))));
        }
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", "x@example.com", "password", "whatever-pass"))))
                .andExpect(status().isTooManyRequests());
    }
}
