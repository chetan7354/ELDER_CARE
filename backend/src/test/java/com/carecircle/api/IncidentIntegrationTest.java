package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.incidents.IncidentService;
import com.carecircle.api.jobs.JobRunner;
import com.carecircle.api.notifications.EmailSender;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Brief scenarios 5 (all retries fail → family), 6, 7, 11, 13 and duplicate incident prevention. */
class IncidentIntegrationTest extends IntegrationTestBase {
    @Autowired JobRunner runner;
    @Autowired IncidentService incidents;
    @MockitoBean EmailSender email;

    Session son;
    Session ops;
    UUID senior;

    @BeforeEach
    void setUp() throws Exception {
        son = registerFamily("Amit", "amit@example.com");
        senior = createSenior(son);
        ops = staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA);
        Map<String, Object> m = new HashMap<>();
        m.put("purpose", "SCHEDULED_CALLS");
        m.put("status", "GRANTED");
        m.put("grantedByType", "SENIOR");
        m.put("method", "VERBAL_CALL");
        m.put("evidenceRef", "test-call");
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), m).andExpect(status().isCreated());
    }

    // Scenario 5 + 7: all retries fail, family alerted, nobody responds → care team.
    @Test
    void unreachableAlertsFamilyThenEscalatesWhenNobodyResponds() throws Exception {
        unreachableCheckin();
        String id = onlyIncident();
        String d = detail(son, id);
        assertThat((String) JsonPath.read(d, "$.incident.category")).isEqualTo("REPEATED_UNANSWERED");
        assertThat((String) JsonPath.read(d, "$.incident.status")).isEqualTo("OPEN");
        assertThat((String) JsonPath.read(d, "$.incident.reference")).startsWith("INC-");

        String inbox = perform(son, get("/api/v1/me/notifications")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(inbox, "$[*].title")).containsExactly("Important: we couldn't reach Sharma ji");
        // The alert text carries no health information.
        assertThat((String) JsonPath.read(inbox, "$[0].body")).doesNotContainIgnoringCase("medicine").doesNotContainIgnoringCase("pain");

        // Email: no provider configured → recorded as NOT_CONFIGURED, never "sent".
        runner.runOnce();
        assertThat(jdbc.queryForObject("select status from notifications where channel = 'EMAIL'", String.class)).isEqualTo("NOT_CONFIGURED");

        // 19 minutes: still with the family.
        clock.advance(Duration.ofMinutes(19));
        runner.runOnce();
        assertThat(incidentStatus(id)).isEqualTo("OPEN");
        perform(ops, get("/api/v1/ops/incidents")).andExpect(jsonPath("$[0].status").value("OPEN"));

        clock.advance(Duration.ofMinutes(2));
        runner.runOnce();
        assertThat(incidentStatus(id)).isEqualTo("ESCALATED");
        assertThat((List<String>) JsonPath.read(detail(ops, id), "$.timeline[*].type")).contains("ESCALATED_TO_CARE_TEAM");
    }

    // Scenario 6: family acknowledges.
    @Test
    void familyConfirmsSafeResolvesAndLaterEscalationIsANoOp() throws Exception {
        unreachableCheckin();
        String id = onlyIncident();
        perform(son, post("/api/v1/incidents/" + id + "/family-response"), Map.of("action", "CONTACTED_SAFE", "note", "Spoke to Papa, phone was on silent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.status").value("RESOLVED"))
                .andExpect(jsonPath("$.incident.resolutionOutcome").value("SAFE_CONFIRMED_BY_FAMILY"));
        clock.advance(Duration.ofMinutes(30));
        runner.runOnce();
        assertThat(incidentStatus(id)).isEqualTo("RESOLVED");
        perform(son, post("/api/v1/incidents/" + id + "/family-response"), Map.of("action", "CONTACTED_SAFE"))
                .andExpect(status().isConflict());
    }

    @Test
    void familyAsksToCallAgainStartsAFollowUpCallAndPostponesEscalation() throws Exception {
        unreachableCheckin();
        String id = onlyIncident();
        clock.advance(Duration.ofMinutes(5));
        perform(son, post("/api/v1/incidents/" + id + "/family-response"), Map.of("action", "REQUEST_CALL_AGAIN"))
                .andExpect(status().isOk());
        runner.runOnce();
        runner.runOnce();
        assertThat(openCalls()).hasSize(1);
        assertThat((List<String>) JsonPath.read(detail(son, id), "$.timeline[*].type")).contains("FOLLOW_UP_CALL_STARTED");
        // The original 20-minute deadline (15 minutes from now) no longer escalates it.
        clock.advance(Duration.ofMinutes(16));
        runner.runOnce();
        assertThat(incidentStatus(id)).isEqualTo("OPEN");
    }

    // Scenario 11: explicit emergency.
    @Test
    void possibleEmergencyGoesToCareTeamImmediatelyAndOnlyStaffCanClose() throws Exception {
        String call = startCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        sim("/calls/" + call + "/say", Map.of("text", "main bathroom mein gir gaya"));

        String id = onlyIncident();
        String d = detail(ops, id);
        assertThat((String) JsonPath.read(d, "$.incident.category")).isEqualTo("REPORTED_FALL");
        assertThat((String) JsonPath.read(d, "$.incident.priority")).isEqualTo("CRITICAL");
        assertThat((String) JsonPath.read(d, "$.incident.status")).isEqualTo("ESCALATED"); // no waiting for the family
        assertThat((String) JsonPath.read(d, "$.detail")).contains("gir gaya");
        String inbox = perform(son, get("/api/v1/me/notifications")).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(inbox, "$[0].body")).contains("112");

        // Family saying "they're fine" is recorded but does not close a possible emergency.
        perform(son, post("/api/v1/incidents/" + id + "/family-response"), Map.of("action", "CONTACTED_SAFE"))
                .andExpect(jsonPath("$.incident.status").value("ESCALATED"));
        perform(son, post("/api/v1/incidents/" + id + "/resolve"), Map.of("outcome", "FALSE_ALARM", "note", "x"))
                .andExpect(status().isForbidden());

        perform(ops, post("/api/v1/incidents/" + id + "/assign")).andExpect(jsonPath("$.incident.assignedToName").value("Staff OPS_AGENT"));
        perform(ops, post("/api/v1/incidents/" + id + "/resolve"), Map.of("outcome", "SAFE_CONFIRMED_BY_STAFF"))
                .andExpect(status().isBadRequest()); // a note is required
        perform(ops, post("/api/v1/incidents/" + id + "/resolve"), Map.of("outcome", "SAFE_CONFIRMED_BY_STAFF", "note", "Called him, he slipped but is fine; neighbour is with him"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.incident.status").value("RESOLVED"));
        assertThat(auditCount("INCIDENT_RESOLVED")).isEqualTo(1);
    }

    @Test
    void repeatedTriggerAddsToTheSameIncidentAndEscalates() throws Exception {
        unreachableCheckin();
        clock.advance(Duration.ofMinutes(1));
        unreachableCheckin();
        assertThat(jdbc.queryForObject("select count(*) from incidents", Long.class)).isEqualTo(1);
        String id = onlyIncident();
        assertThat(incidentStatus(id)).isEqualTo("ESCALATED");
        assertThat((List<String>) JsonPath.read(detail(ops, id), "$.timeline[*].type")).contains("TRIGGERED_AGAIN");
        // Family is alerted once per incident, not once per trigger.
        assertThat(jdbc.queryForObject("select count(*) from notifications where channel = 'IN_APP'", Long.class)).isEqualTo(1);
    }

    // Scenario 13: two workers open the same incident at the same moment.
    @Test
    void concurrentTriggersCreateExactlyOneIncident() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<UUID>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return incidents.open(senior, "REPEATED_UNANSWERED", "MEDIUM", "CHECKIN_ENGINE", null, "worker", null);
                }));
            }
            go.countDown();
            java.util.Set<UUID> ids = new java.util.HashSet<>();
            for (Future<UUID> f : results) ids.add(f.get());
            assertThat(ids).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from incidents", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from incident_events where type = 'TRIGGERED_AGAIN'", Long.class)).isEqualTo(3);
    }

    @Test
    void familyCanAskForAVisitDirectly() throws Exception {
        perform(son, post("/api/v1/seniors/" + senior + "/incidents/visit-request"), Map.of("note", "Mummy sounded confused on the phone"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.incident.category").value("FAMILY_REQUESTED_VISIT"))
                .andExpect(jsonPath("$.incident.status").value("ESCALATED"));
    }

    @Test
    void accessRules() throws Exception {
        unreachableCheckin();
        String id = onlyIncident();
        Session stranger = registerFamily("Stranger", "x@example.com");
        perform(stranger, get("/api/v1/incidents/" + id)).andExpect(status().isNotFound());
        perform(stranger, post("/api/v1/incidents/" + id + "/family-response"), Map.of("action", "CONTACTED_SAFE")).andExpect(status().isNotFound());
        perform(son, get("/api/v1/ops/incidents")).andExpect(status().isForbidden());
        Session plainOps = staff(Role.OPS_AGENT);
        perform(plainOps, get("/api/v1/incidents/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").doesNotExist()).andExpect(jsonPath("$.detailHidden").value(true));
    }

    @Test
    void emailIsMarkedSentOnlyWhenTheProviderAcceptsIt() throws Exception {
        when(email.isConfigured()).thenReturn(true);
        doThrow(new RuntimeException("SMTP down")).when(email).send(anyString(), anyString(), anyString());
        unreachableCheckin();
        runner.runOnce();
        assertThat(jdbc.queryForObject("select status from notifications where channel = 'EMAIL'", String.class)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select last_error from notifications where channel = 'EMAIL'", String.class)).contains("SMTP down");

        org.mockito.Mockito.reset(email);
        when(email.isConfigured()).thenReturn(true);
        clock.advance(Duration.ofMinutes(10)); // past the retry backoff
        runner.runOnce();
        assertThat(jdbc.queryForObject("select status from notifications where channel = 'EMAIL'", String.class)).isEqualTo("SENT");
        org.mockito.Mockito.verify(email).send(org.mockito.ArgumentMatchers.eq("amit@example.com"),
                org.mockito.ArgumentMatchers.contains("couldn't reach"), anyString());
    }

    // ---- helpers ----

    private void unreachableCheckin() throws Exception {
        String call = startCall();
        sim("/calls/" + call + "/events", Map.of("event", "INVALID_NUMBER")); // not retried → unreachable at once
    }

    private String startCall() throws Exception {
        sim("/checkins", Map.of("seniorId", senior.toString(), "slot", "MORNING"));
        List<String> calls = openCalls();
        assertThat(calls).hasSize(1);
        return calls.get(0);
    }

    private List<String> openCalls() throws Exception {
        return JsonPath.read(perform(ops, get("/api/v1/simulator/calls")).andReturn().getResponse().getContentAsString(), "$[*].callId");
    }

    private String sim(String path, Object body) throws Exception {
        return perform(ops, post("/api/v1/simulator" + path), body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String onlyIncident() throws Exception {
        String body = perform(son, get("/api/v1/seniors/" + senior + "/incidents")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$[*].id");
        assertThat(ids).hasSize(1);
        return ids.get(0);
    }

    private String detail(Session who, String id) throws Exception {
        return perform(who, get("/api/v1/incidents/" + id)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String incidentStatus(String id) {
        return jdbc.queryForObject("select status from incidents where id = ?::uuid", String.class, id);
    }
}
