package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Medicines: who can manage them, and how check-in answers become per-dose records. Scenario 14. */
class MedicationIntegrationTest extends IntegrationTestBase {
    Session son;
    Session ops;
    UUID senior;
    UUID checkin;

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

    @Test
    void primaryFamilyMemberManagesMedicinesWithVersionCheck() throws Exception {
        String created = addMed(son, "Amlodipine 5mg", "BP ki goli", List.of("MORNING", "EVENING"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.slots.length()").value(2))
                .andExpect(jsonPath("$.dosageText").value("1 tablet after breakfast, as prescribed"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        Map<String, Object> edit = medBody("Amlodipine 5mg", "BP ki goli", List.of("MORNING"));
        edit.put("version", 0);
        perform(son, put("/api/v1/seniors/" + senior + "/medications/" + id), edit)
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        perform(son, put("/api/v1/seniors/" + senior + "/medications/" + id), edit) // stale version 0
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_UPDATE"));

        perform(son, post("/api/v1/seniors/" + senior + "/medications/" + id + "/stop"), Map.of("reason", "Doctor changed prescription"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("STOPPED"));
        assertThat(auditCount("MEDICATION_ADDED")).isEqualTo(1);
        // Medicine names and doses never go into the audit log.
        Long leaked = jdbc.queryForObject("select count(*) from audit_logs where details::text ilike '%amlodipine%'", Long.class);
        assertThat(leaked).isZero();
    }

    @Test
    void validationAndAccessRules() throws Exception {
        Map<String, Object> bad = medBody("X", null, List.of("NIGHT"));
        perform(son, post("/api/v1/seniors/" + senior + "/medications"), bad).andExpect(status().isBadRequest());
        Map<String, Object> dates = medBody("X", null, List.of("MORNING"));
        dates.put("endDate", LocalDate.now().minusDays(10).toString());
        perform(son, post("/api/v1/seniors/" + senior + "/medications"), dates)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DATES"));

        // A stranger can't see that the senior exists.
        Session stranger = registerFamily("Stranger", "x@example.com");
        perform(stranger, get("/api/v1/seniors/" + senior + "/medications")).andExpect(status().isNotFound());

        // A sibling with health view but without "manage medicines" can read but not change.
        Session viewer = join("neha@example.com", true, false);
        addMed(son, "Metformin", "sugar ki dawai", List.of("MORNING")).andExpect(status().isCreated());
        perform(viewer, get("/api/v1/seniors/" + senior + "/medications")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        addMed(viewer, "Other", null, List.of("MORNING")).andExpect(status().isForbidden());

        // A sibling without health access can't read medicines at all.
        Session noHealth = join("ravi@example.com", false, false);
        perform(noHealth, get("/api/v1/seniors/" + senior + "/medications")).andExpect(status().isForbidden());

        // Staff need HEALTH_DATA.
        Session plainOps = staff(Role.OPS_AGENT);
        perform(plainOps, get("/api/v1/seniors/" + senior + "/medications")).andExpect(status().isForbidden());
        perform(ops, get("/api/v1/seniors/" + senior + "/medications")).andExpect(status().isOk());
    }

    @Test
    void aiAsksAboutEachDueMedicineByNameAndRecordsEachAnswer() throws Exception {
        String bp = JsonPath.read(addMed(son, "Amlodipine 5mg", "BP ki goli", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        String sugar = JsonPath.read(addMed(son, "Metformin 500", "sugar ki dawai", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        addMed(son, "Atorvastatin", "cholesterol ki goli", List.of("EVENING")).andExpect(status().isCreated()); // not due in the morning

        String call = startMorningCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        say(call, "theek hoon");
        String q1 = say(call, "haan neend achhi aayi");
        assertThat((String) JsonPath.read(q1, "$.aiText")).contains("BP ki goli").doesNotContain("Amlodipine");
        String q2 = say(call, "haan le li");
        assertThat((String) JsonPath.read(q2, "$.aiText")).contains("sugar ki dawai");
        String q3 = say(call, "nahi, bhool gaya");
        assertThat((String) JsonPath.read(q3, "$.aiText")).contains("Doctor ne jaise bataya").doesNotContain("cholesterol");
        say(call, "nahi kuch nahi chahiye");
        sim("/calls/" + call + "/events", Map.of("event", "COMPLETED"));

        String hist = perform(son, get("/api/v1/seniors/" + senior + "/medications/history")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + bp + "')].status")).containsExactly("TAKEN_CONFIRMED");
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + sugar + "')].status")).containsExactly("NOT_TAKEN");
        assertThat((List<String>) JsonPath.read(hist, "$[*].source")).containsOnly("AI_CALL");
        assertThat((List<Object>) JsonPath.read(hist, "$")).hasSize(2);

        String c = checkinView();
        assertThat((String) JsonPath.read(c, "$.state")).isEqualTo("COMPLETED_WITH_CONCERN");
        assertThat((String) JsonPath.read(c, "$.medicines")).isEqualTo("NOT_TAKEN");
        assertThat((List<String>) JsonPath.read(c, "$.concerns")).contains("MEDICINE_NOT_TAKEN: sugar ki dawai");
    }

    @Test
    void unclearOrUnaskedMedicineIsNeverAssumedTaken() throws Exception {
        String bp = JsonPath.read(addMed(son, "Amlodipine", "BP ki goli", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        String call = startMorningCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        say(call, "theek hoon");
        // Parent hangs up before the medicine question.
        sim("/calls/" + call + "/events", Map.of("event", "COMPLETED"));
        String hist = perform(son, get("/api/v1/seniors/" + senior + "/medications/history")).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + bp + "')].status")).containsExactly("UNABLE_TO_CONFIRM");
        assertThat((List<String>) JsonPath.read(checkinView(), "$.concerns")).contains("MEDICINE_NOT_CONFIRMED: BP ki goli");
    }

    @Test
    void doctorStoppedItIsRecordedAsReportedAndFlaggedForVerification() throws Exception {
        String bp = JsonPath.read(addMed(son, "Amlodipine", "BP ki goli", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        String call = startMorningCall();
        sim("/calls/" + call + "/events", Map.of("event", "ANSWERED"));
        sim("/calls/" + call + "/conversation", Map.of());
        say(call, "theek hoon");
        say(call, "haan");
        String reply = say(call, "doctor ne band kar di hai");
        // The AI does not comment on whether stopping is right.
        assertThat((String) JsonPath.read(reply, "$.aiText")).doesNotContainIgnoringCase("band").doesNotContainIgnoringCase("stop");
        say(call, "nahi");
        sim("/calls/" + call + "/events", Map.of("event", "COMPLETED"));
        String hist = perform(son, get("/api/v1/seniors/" + senior + "/medications/history")).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + bp + "')].status")).containsExactly("SKIPPED_PER_DOCTOR");
        assertThat((String) JsonPath.read(checkinView(), "$.state")).isEqualTo("COMPLETED_WITH_CONCERN");
    }

    @Test
    void unreachableCheckinMarksDueMedicinesUnableToConfirm() throws Exception {
        String bp = JsonPath.read(addMed(son, "Amlodipine", "BP ki goli", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        String call = startMorningCall();
        sim("/calls/" + call + "/events", Map.of("event", "INVALID_NUMBER"));
        String hist = perform(son, get("/api/v1/seniors/" + senior + "/medications/history")).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + bp + "')].status")).containsExactly("UNABLE_TO_CONFIRM");
        assertThat((List<String>) JsonPath.read(hist, "$[*].source")).containsOnly("SYSTEM");
    }

    @Test
    void familyVerifiedDoseOverridesAiAndIsNotOverwrittenByIt() throws Exception {
        String bp = JsonPath.read(addMed(son, "Amlodipine", "BP ki goli", List.of("MORNING")).andReturn().getResponse().getContentAsString(), "$.id");
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        perform(son, post("/api/v1/seniors/" + senior + "/medications/" + bp + "/doses"),
                Map.of("doseDate", today, "slot", "MORNING", "status", "TAKEN_CONFIRMED", "note", "I phoned Papa, he took it"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("FAMILY"))
                .andExpect(jsonPath("$.recordedByName").value("Amit"));
        perform(son, post("/api/v1/seniors/" + senior + "/medications/" + bp + "/doses"),
                Map.of("doseDate", LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(2).toString(), "slot", "MORNING", "status", "TAKEN_CONFIRMED"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FUTURE_DOSE"));

        // A later unreachable call for the same dose must not overwrite what the son verified.
        String call = startMorningCall();
        sim("/calls/" + call + "/events", Map.of("event", "INVALID_NUMBER"));
        String hist = perform(son, get("/api/v1/seniors/" + senior + "/medications/history")).andReturn().getResponse().getContentAsString();
        // Only assert when the check-in's date is today in IST (always true unless the test straddles midnight).
        assertThat((List<String>) JsonPath.read(hist, "$[?(@.medicationId=='" + bp + "' && @.doseDate=='" + today + "')].source"))
                .containsExactly("FAMILY");
    }

    // ---- helpers ----

    private Map<String, Object> medBody(String name, String spoken, List<String> slots) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("spokenName", spoken);
        m.put("dosageText", "1 tablet after breakfast, as prescribed");
        m.put("prescriberName", "Dr. Mehta");
        m.put("slots", slots);
        m.put("startDate", LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(1).toString());
        return m;
    }

    private org.springframework.test.web.servlet.ResultActions addMed(Session who, String name, String spoken, List<String> slots) throws Exception {
        return perform(who, post("/api/v1/seniors/" + senior + "/medications"), medBody(name, spoken, slots));
    }

    private Session join(String email, boolean health, boolean meds) throws Exception {
        Map<String, Object> inv = new HashMap<>();
        inv.put("email", email);
        inv.put("relationship", "DAUGHTER");
        inv.put("canViewHealth", health);
        inv.put("canManageMedications", meds);
        String token = JsonPath.read(perform(son, post("/api/v1/seniors/" + senior + "/invitations"), inv)
                .andReturn().getResponse().getContentAsString(), "$.token");
        Session s = registerFamily("Member", email);
        perform(s, post("/api/v1/invitations/accept"), Map.of("token", token)).andExpect(status().isOk());
        return s;
    }

    private String startMorningCall() throws Exception {
        String body = sim("/checkins", Map.of("seniorId", senior.toString(), "slot", "MORNING"));
        checkin = UUID.fromString(JsonPath.read(body, "$.checkinId"));
        List<String> calls = JsonPath.read(perform(ops, get("/api/v1/simulator/calls")).andReturn().getResponse().getContentAsString(), "$[*].callId");
        assertThat(calls).hasSize(1);
        return calls.get(0);
    }

    private String say(String call, String text) throws Exception {
        return sim("/calls/" + call + "/say", Map.of("text", text));
    }

    private String sim(String path, Object body) throws Exception {
        return perform(ops, post("/api/v1/simulator" + path), body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String checkinView() throws Exception {
        String body = perform(son, get("/api/v1/seniors/" + senior + "/checkins")).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> match = JsonPath.read(body, "$[?(@.id=='" + checkin + "')]");
        assertThat(match).hasSize(1);
        return json.writeValueAsString(match.get(0));
    }
}
