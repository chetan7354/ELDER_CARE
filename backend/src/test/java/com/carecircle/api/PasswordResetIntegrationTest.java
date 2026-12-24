package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carecircle.api.notifications.EmailSender;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

/** "Forgot password": no account discovery, single-use short-lived links, sessions ended on reset. */
class PasswordResetIntegrationTest extends IntegrationTestBase {
    @MockitoBean EmailSender email;

    @BeforeEach
    void emailOn() {
        when(email.isConfigured()).thenReturn(true);
    }

    private ResultActions request(String addr) throws Exception {
        return mvc.perform(post("/api/v1/auth/password-reset/request").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", addr))));
    }

    private ResultActions confirm(String token, String pw) throws Exception {
        return mvc.perform(post("/api/v1/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token, "newPassword", pw))));
    }

    private int loginStatus(String addr, String pw) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", addr, "password", pw))))
                .andReturn().getResponse().getStatus();
    }

    /** Waits for the email (sent off the request thread) and pulls the token out of its link. */
    private String emailedToken(String to, int nth) throws Exception {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(email, timeout(5000).times(nth)).send(eq(to), anyString(), body.capture());
        Matcher m = Pattern.compile("/reset-password#token=([A-Za-z0-9_-]+)").matcher(body.getAllValues().getLast());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    @Test
    void forgottenPasswordIsResetByEmailLinkAndOldSessionsEnd() throws Exception {
        Session s = registerFamily("Meena Rao", "meena@example.com");
        request("Meena@Example.com").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("If an account uses this email")));
        String token = emailedToken("meena@example.com", 1);

        confirm(token, "Brand-New-Pass-9081").andExpect(status().isNoContent());
        assertThat(loginStatus("meena@example.com", "Brand-New-Pass-9081")).isEqualTo(200);
        assertThat(loginStatus("meena@example.com", PASSWORD)).isEqualTo(401);
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", s.refreshToken()))))
                .andExpect(status().isUnauthorized());
        assertThat(auditCount("PASSWORD_RESET_COMPLETED")).isEqualTo(1);
        // Only the hash is stored, never the token itself.
        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens where token_hash = ?", Long.class, token)).isZero();
    }

    @Test
    void unknownEmailGetsTheSameAnswerAndNoEmail() throws Exception {
        String known = request("nobody@example.com").andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        registerFamily("Real Person", "real@example.com");
        String real = request("real@example.com").andReturn().getResponse().getContentAsString();
        assertThat(known).isEqualTo(real);
        emailedToken("real@example.com", 1);
        verify(email, never()).send(eq("nobody@example.com"), anyString(), anyString());
    }

    @Test
    void linkWorksOnceAndExpiresAfterThirtyMinutes() throws Exception {
        registerFamily("Arjun Das", "arjun@example.com");
        request("arjun@example.com");
        String first = emailedToken("arjun@example.com", 1);
        confirm(first, "Brand-New-Pass-9081").andExpect(status().isNoContent());
        confirm(first, "Another-New-Pass-77").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RESET_LINK_INVALID"));

        request("arjun@example.com");
        String second = emailedToken("arjun@example.com", 2);
        clock.advance(Duration.ofMinutes(31));
        confirm(second, "Another-New-Pass-77").andExpect(status().isBadRequest());
        assertThat(loginStatus("arjun@example.com", "Brand-New-Pass-9081")).isEqualTo(200);
    }

    @Test
    void aNewRequestRetiresTheOlderLink() throws Exception {
        registerFamily("Kavya Iyer", "kavya@example.com");
        request("kavya@example.com");
        String older = emailedToken("kavya@example.com", 1);
        request("kavya@example.com");
        String newer = emailedToken("kavya@example.com", 2);
        confirm(older, "Brand-New-Pass-9081").andExpect(status().isBadRequest());
        confirm(newer, "Brand-New-Pass-9081").andExpect(status().isNoContent());
    }

    @Test
    void weakPasswordIsRefusedAndTheLinkStaysUsable() throws Exception {
        registerFamily("Rohit Sen", "rohit@example.com");
        request("rohit@example.com");
        String token = emailedToken("rohit@example.com", 1);
        confirm(token, "short").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        confirm(token, "Brand-New-Pass-9081").andExpect(status().isNoContent());
    }

    @Test
    void resetClearsALockout() throws Exception {
        registerFamily("Lata Joshi", "lata@example.com");
        for (int i = 0; i < 5; i++) loginStatus("lata@example.com", "wrong-password-xx");
        rateLimiter.reset();
        assertThat(loginStatus("lata@example.com", PASSWORD)).isEqualTo(423);
        request("lata@example.com");
        confirm(emailedToken("lata@example.com", 1), "Brand-New-Pass-9081").andExpect(status().isNoContent());
        assertThat(loginStatus("lata@example.com", "Brand-New-Pass-9081")).isEqualTo(200);
    }

    @Test
    void withoutAnEmailProviderNothingIsSentAndThePageCanSaySo() throws Exception {
        when(email.isConfigured()).thenReturn(false);
        registerFamily("Neha Gupta", "neha@example.com");
        mvc.perform(get("/api/v1/auth/password-reset/availability")).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailAvailable").value(false));
        request("neha@example.com").andExpect(status().isAccepted());
        Thread.sleep(300);
        verify(email, never()).send(anyString(), anyString(), anyString());
        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens", Long.class)).isZero();
    }

    @Test
    void requestsArePerEmailRateLimited() throws Exception {
        registerFamily("Sunil Roy", "sunil@example.com");
        for (int i = 0; i < 3; i++) request("sunil@example.com").andExpect(status().isAccepted());
        request("sunil@example.com").andExpect(status().isTooManyRequests());
    }
}
