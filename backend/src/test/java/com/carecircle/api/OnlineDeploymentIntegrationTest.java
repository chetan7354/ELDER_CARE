package com.carecircle.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The web app may pass each visitor's IP, but only with the shared key; otherwise the socket IP counts. */
@TestPropertySource(properties = "app.security.bff-proxy-key=test-proxy-key-0123456789-abcdefghijklmnop")
class OnlineDeploymentIntegrationTest extends IntegrationTestBase {
    private static final String KEY = "test-proxy-key-0123456789-abcdefghijklmnop";
    private int n;

    private MockHttpServletRequestBuilder register() throws Exception {
        n++;
        return post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("fullName", "Visitor " + n, "email", "v" + n + "@example.com", "password", PASSWORD)));
    }

    @Test
    void visitorsBehindTheWebAppAreRateLimitedSeparately() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(register().header("X-CareCircle-Proxy-Key", KEY).header("X-CareCircle-Client-Ip", "203.0.113.7"))
                    .andExpect(status().isCreated());
        }
        mvc.perform(register().header("X-CareCircle-Proxy-Key", KEY).header("X-CareCircle-Client-Ip", "203.0.113.7"))
                .andExpect(status().isTooManyRequests());
        // A different visitor is not blocked by the first one's attempts.
        mvc.perform(register().header("X-CareCircle-Proxy-Key", KEY).header("X-CareCircle-Client-Ip", "198.51.100.20"))
                .andExpect(status().isCreated());
        Integer ip = jdbc.queryForObject("select count(*) from audit_logs where ip = '198.51.100.20'", Integer.class);
        org.assertj.core.api.Assertions.assertThat(ip).isPositive();
    }

    @Test
    void aWrongKeyCannotSpoofTheClientIp() throws Exception {
        for (int i = 0; i < 10; i++) mvc.perform(register()).andExpect(status().isCreated());
        // Same socket address, pretending to be someone else without the real key: still limited.
        mvc.perform(register().header("X-CareCircle-Proxy-Key", "guess-guess-guess-guess-guess-guess-1")
                        .header("X-CareCircle-Client-Ip", "192.0.2.99"))
                .andExpect(status().isTooManyRequests());
        mvc.perform(register().header("X-CareCircle-Client-Ip", "192.0.2.99"))
                .andExpect(status().isTooManyRequests());
    }
}
