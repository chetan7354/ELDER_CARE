package com.carecircle.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import com.carecircle.api.identity.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests run against a real PostgreSQL (see TESTING.md). Each test starts from empty tables.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(IntegrationTestBase.TestClock.class)
public abstract class IntegrationTestBase {
    @org.springframework.boot.test.context.TestConfiguration
    static class TestClock {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        MutableClock mutableClock() { return new MutableClock(); }
    }

    @Autowired protected MutableClock clock;
    protected static final String PASSWORD = "Correct-Horse-42";

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected UserRepository users;
    @Autowired protected PasswordEncoder encoder;
    @Autowired protected RateLimiter rateLimiter;

    private int phoneCounter = 0;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("""
                truncate notifications, incident_events, incidents, medication_logs, medications, jobs, provider_webhook_events, call_sessions, call_attempts, wellness_checkins, call_schedules,
                         audit_logs, consent_records, health_profiles, emergency_contacts, family_invitations,
                         family_relationships, elderly_profiles, refresh_tokens, users restart identity cascade
                """);
        rateLimiter.reset();
        clock.set(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    protected record Session(UUID userId, String accessToken, String refreshToken, String email) {}

    protected Session registerFamily(String name, String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("fullName", name, "email", email, "password", PASSWORD))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return session(body, email);
    }

    protected Session login(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("identifier", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return session(body, email);
    }

    protected Session staff(Role role, StaffPermission... perms) throws Exception {
        String email = role.name().toLowerCase() + UUID.randomUUID().toString().substring(0, 6) + "@care.test";
        User u = new User(email, null, encoder.encode(PASSWORD), "Staff " + role, role);
        u.setPermissions(Set.of(perms));
        users.saveAndFlush(u);
        return login(email, PASSWORD);
    }

    private Session session(String body, String email) {
        return new Session(UUID.fromString(JsonPath.read(body, "$.user.id")), JsonPath.read(body, "$.accessToken"),
                JsonPath.read(body, "$.refreshToken"), email);
    }

    protected String nextPhone() {
        phoneCounter++;
        return "+9198765" + String.format("%05d", phoneCounter);
    }

    protected Map<String, Object> seniorPayload(String phone) {
        Map<String, Object> address = new HashMap<>();
        address.put("line1", "12 Gandhi Nagar");
        address.put("city", "Jaipur");
        address.put("state", "Rajasthan");
        address.put("postalCode", "302015");
        Map<String, Object> m = new HashMap<>();
        m.put("fullName", "Ramesh Sharma");
        m.put("preferredName", "Sharma");
        m.put("honorific", "ji");
        m.put("phone", phone);
        m.put("preferredLanguage", "hinglish");
        m.put("address", address);
        m.put("accessNotes", "Key with neighbour at No. 14");
        m.put("yourRelationship", "SON");
        return m;
    }

    protected UUID createSenior(Session s) throws Exception {
        String body = perform(s, post("/api/v1/seniors"), seniorPayload(nextPhone()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    protected ResultActions perform(Session s, MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + s.accessToken()));
    }

    protected ResultActions perform(Session s, MockHttpServletRequestBuilder req, Object body) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + s.accessToken())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    protected long auditCount(String action) {
        return jdbc.queryForObject("select count(*) from audit_logs where action = ?", Long.class, action);
    }
}
