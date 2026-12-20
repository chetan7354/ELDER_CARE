package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import java.util.Map;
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

        // Replaying the old token = theft signal.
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
