package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** "Never show Safe simply because there are no alerts": each status needs evidence. */
class FamilyDashboardIntegrationTest extends IntegrationTestBase {
    Session son;
    Session ops;
    UUID senior;

    @BeforeEach
    void setUp() throws Exception {
        son = registerFamily("Amit", "amit@example.com");
        senior = createSenior(son);
        ops = staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA);
    }

    @Test
    void noConsentMeansCheckinsNotRunning() throws Exception {
        assertThat(code()).isEqualTo("NOT_ACTIVE");
    }

    @Test
    void activeButNoCallYetIsNotYetContactedNeverSafe() throws Exception {
        consent();
        String d = mine();
        assertThat((String) JsonPath.read(d, "$.safety.code")).isEqualTo("NOT_YET_CONTACTED");
        assertThat((Object) JsonPath.read(d, "$.safety.at")).isNull();
        assertThat((Integer) JsonPath.read(d, "$.activeAlerts")).isZero();
    }

    @Test
    void completedCallIsCheckinCompletedWithTimeAndMedicineCounts() throws Exception {
        consent();
        perform(son, post("/api/v1/seniors/" + senior + "/medications"), Map.of("name", "Amlodipine", "spokenName", "BP ki goli",
                "slots", List.of("MORNING", "AFTERNOON", "EVENING"), "startDate", java.time.LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isCreated());
        String call = startCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        say(call, "theek hoon");
        say(call, "haan");
        say(call, "haan le li");
        say(call, "nahi");
        sim("/calls/" + call + "/events", Map.of("event", "COMPLETED"));
        String d = mine();
        assertThat((String) JsonPath.read(d, "$.safety.code")).isEqualTo("CHECKIN_COMPLETED");
        assertThat((Object) JsonPath.read(d, "$.safety.at")).isNotNull();
        assertThat((Integer) JsonPath.read(d, "$.checkinsCompleted")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(d, "$.medicines.confirmed")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(d, "$.medicines.due")).isEqualTo(3);
        assertThat((List<String>) JsonPath.read(d, "$.timeline[*].text")).contains("Check-in call completed", "Amlodipine: taken (confirmed)");
        assertThat(d).doesNotContain("\"SAFE\"");
    }

    @Test
    void unreachableIsUnableToVerifyUntilSomeoneConfirms() throws Exception {
        consent();
        sim("/calls/" + startCall() + "/events", Map.of("event", "INVALID_NUMBER"));
        assertThat(code()).isEqualTo("UNABLE_TO_VERIFY");
        String inc = JsonPath.read(perform(son, get("/api/v1/seniors/" + senior + "/incidents")).andReturn().getResponse().getContentAsString(), "$[0].id");
        perform(son, post("/api/v1/incidents/" + inc + "/family-response"), Map.of("action", "CONTACTED_SAFE")).andExpect(status().isOk());
        String d = mine();
        assertThat((String) JsonPath.read(d, "$.safety.code")).isEqualTo("CONFIRMED_SAFE");
        assertThat((String) JsonPath.read(d, "$.safety.text")).contains("family member confirmed");
    }

    @Test
    void possibleEmergencyShowsEmergencyInProgress() throws Exception {
        consent();
        String call = startCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        say(call, "seene mein dard ho raha hai");
        assertThat(code()).isEqualTo("EMERGENCY_IN_PROGRESS");
    }

    @Test
    void memberWithoutHealthAccessGetsNoMedicineData() throws Exception {
        consent();
        String token = JsonPath.read(perform(son, post("/api/v1/seniors/" + senior + "/invitations"),
                Map.of("email", "neha@example.com", "relationship", "DAUGHTER")).andReturn().getResponse().getContentAsString(), "$.token");
        Session daughter = registerFamily("Neha", "neha@example.com");
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token)).andExpect(status().isOk());
        perform(daughter, get("/api/v1/family/dashboard")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].medicines").doesNotExist())
                .andExpect(jsonPath("$[0].safety.code").value("NOT_YET_CONTACTED"));
        perform(ops, get("/api/v1/family/dashboard")).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private void consent() throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("purpose", "SCHEDULED_CALLS");
        m.put("status", "GRANTED");
        m.put("grantedByType", "SENIOR");
        m.put("method", "VERBAL_CALL");
        m.put("evidenceRef", "test-call");
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), m).andExpect(status().isCreated());
    }

    private String startCall() throws Exception {
        sim("/checkins", Map.of("seniorId", senior.toString(), "slot", "MORNING"));
        List<String> calls = JsonPath.read(perform(ops, get("/api/v1/simulator/calls")).andReturn().getResponse().getContentAsString(), "$[*].callId");
        assertThat(calls).hasSize(1);
        return calls.get(0);
    }

    private void say(String call, String text) throws Exception {
        sim("/calls/" + call + "/say", Map.of("text", text));
    }

    private String sim(String path, Object body) throws Exception {
        return perform(ops, post("/api/v1/simulator" + path), body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String mine() throws Exception {
        String body = perform(son, get("/api/v1/family/dashboard")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> list = JsonPath.read(body, "$");
        assertThat(list).hasSize(1);
        return json.writeValueAsString(list.get(0));
    }

    private String code() throws Exception {
        return JsonPath.read(mine(), "$.safety.code");
    }
}
