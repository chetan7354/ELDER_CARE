package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SeniorAccessIntegrationTest extends IntegrationTestBase {

    @Test
    void newSeniorStartsPendingConsentWithCreatorAsPrimary() throws Exception {
        Session son = registerFamily("Amit Sharma", "amit@example.com");
        UUID senior = createSenior(son);
        perform(son, get("/api/v1/seniors/" + senior))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_CONSENT"))
                .andExpect(jsonPath("$.myAccess.isPrimary").value(true))
                .andExpect(jsonPath("$.accessNotes").value("Key with neighbour at No. 14"));
        perform(son, get("/api/v1/seniors"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].iAmPrimary").value(true));
        assertThat(auditCount("SENIOR_CREATED")).isEqualTo(1);
    }

    @Test
    void unrelatedFamilyUserCannotSeeOrChangeAnotherSenior() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        Session stranger = registerFamily("Stranger", "stranger@example.com");
        UUID senior = createSenior(son);

        perform(stranger, get("/api/v1/seniors/" + senior)).andExpect(status().isNotFound());
        perform(stranger, patch("/api/v1/seniors/" + senior), Map.of("version", 0, "preferredName", "Hacked"))
                .andExpect(status().isNotFound());
        perform(stranger, get("/api/v1/seniors/" + senior + "/family")).andExpect(status().isNotFound());
        perform(stranger, get("/api/v1/seniors/" + senior + "/health-profile")).andExpect(status().isNotFound());
        perform(stranger, get("/api/v1/seniors/" + senior + "/consents")).andExpect(status().isNotFound());
        perform(stranger, post("/api/v1/seniors/" + senior + "/invitations"),
                Map.of("email", "stranger2@example.com", "relationship", "OTHER")).andExpect(status().isNotFound());
        perform(stranger, get("/api/v1/seniors")).andExpect(jsonPath("$.length()").value(0));
        // Non-existent and forbidden look the same.
        perform(stranger, get("/api/v1/seniors/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void duplicateSeniorPhoneIsRejected() throws Exception {
        Session a = registerFamily("A", "a@example.com");
        Session b = registerFamily("B", "b@example.com");
        String phone = nextPhone();
        perform(a, post("/api/v1/seniors"), seniorPayload(phone)).andExpect(status().isCreated());
        perform(b, post("/api/v1/seniors"), seniorPayload(phone))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SENIOR_PHONE_EXISTS"));
    }

    @Test
    void invalidSeniorInputIsRejectedWithFieldErrors() throws Exception {
        Session a = registerFamily("A", "a@example.com");
        Map<String, Object> bad = seniorPayload("9876543210");
        bad.put("preferredLanguage", "fr");
        perform(a, post("/api/v1/seniors"), bad)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='phone')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='preferredLanguage')]").exists());
    }

    @Test
    void staleVersionUpdateIsRejected() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        perform(son, patch("/api/v1/seniors/" + senior), Map.of("version", 0, "preferredName", "Ramesh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredName").value("Ramesh"));
        perform(son, patch("/api/v1/seniors/" + senior), Map.of("version", 0, "preferredName", "Again"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_UPDATE"));
    }

    @Test
    void invitationFlowGivesExactlyTheGrantedPermissions() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        String token = invite(son, senior, "neha@example.com", false);

        Session daughter = registerFamily("Neha", "neha@example.com");
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.relationship").value("DAUGHTER"))
                .andExpect(jsonPath("$.isPrimary").value(false))
                .andExpect(jsonPath("$.canViewHealth").value(false));

        perform(daughter, get("/api/v1/seniors/" + senior))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessNotes").doesNotExist());
        perform(daughter, get("/api/v1/seniors/" + senior + "/health-profile")).andExpect(status().isForbidden());
        perform(daughter, patch("/api/v1/seniors/" + senior), Map.of("version", 0, "preferredName", "X"))
                .andExpect(status().isForbidden());
        perform(daughter, post("/api/v1/seniors/" + senior + "/invitations"),
                Map.of("email", "x@example.com", "relationship", "OTHER")).andExpect(status().isForbidden());
        perform(son, get("/api/v1/seniors/" + senior + "/family")).andExpect(jsonPath("$.length()").value(2));

        // Token cannot be reused.
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token))
                .andExpect(status().isConflict());
    }

    @Test
    void invitationCannotBeAcceptedBySomeoneElseWithTheLink() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        String token = invite(son, senior, "neha@example.com", false);
        Session other = registerFamily("Other", "other@example.com");
        perform(other, post("/api/v1/invitations/accept"), Map.of("token", token))
                .andExpect(status().isForbidden());
        perform(other, get("/api/v1/seniors/" + senior)).andExpect(status().isNotFound());
        assertThat(auditCount("FAMILY_INVITATION_MISMATCH")).isEqualTo(1);
    }

    @Test
    void revokedInvitationCannotBeAccepted() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        String body = perform(son, post("/api/v1/seniors/" + senior + "/invitations"),
                Map.of("email", "neha@example.com", "relationship", "DAUGHTER"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        String token = JsonPath.read(body, "$.token");
        perform(son, delete("/api/v1/seniors/" + senior + "/invitations/" + id)).andExpect(status().isNoContent());
        Session daughter = registerFamily("Neha", "neha@example.com");
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_REVOKED"));
    }

    @Test
    void primaryCannotBeRemovedButOthersCanLeave() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        String token = invite(son, senior, "neha@example.com", false);
        Session daughter = registerFamily("Neha", "neha@example.com");
        String rel = JsonPath.read(perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", token))
                .andReturn().getResponse().getContentAsString(), "$.relationshipId");
        java.util.List<String> primaryRels = JsonPath.read(perform(son, get("/api/v1/seniors/" + senior + "/family"))
                .andReturn().getResponse().getContentAsString(), "$[?(@.isPrimary==true)].relationshipId");
        String primaryRel = primaryRels.get(0);

        perform(son, delete("/api/v1/seniors/" + senior + "/family/" + primaryRel))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANNOT_REMOVE_PRIMARY"));
        perform(daughter, delete("/api/v1/seniors/" + senior + "/family/" + rel)).andExpect(status().isNoContent());
        perform(daughter, get("/api/v1/seniors/" + senior)).andExpect(status().isNotFound());
    }

    @Test
    void healthProfileRequiresPermissionAndStaffNeedHealthDataPermission() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Map<String, Object> hp = new HashMap<>();
        hp.put("conditionsSummary", "High blood pressure, knee pain");
        hp.put("bloodGroup", "B+");
        perform(son, put("/api/v1/seniors/" + senior + "/health-profile"), hp)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bloodGroup").value("B+"));

        Session opsNoHealth = staff(Role.OPS_AGENT);
        perform(opsNoHealth, get("/api/v1/seniors/" + senior)).andExpect(status().isOk());
        perform(opsNoHealth, get("/api/v1/seniors/" + senior + "/health-profile")).andExpect(status().isForbidden());

        Session opsHealth = staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA);
        perform(opsHealth, get("/api/v1/seniors/" + senior + "/health-profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditionsSummary").value("High blood pressure, knee pain"));
        assertThat(auditCount("STAFF_SENSITIVE_READ")).isGreaterThanOrEqualTo(2);
        // Health content never lands in the audit log.
        Long leaked = jdbc.queryForObject("select count(*) from audit_logs where details::text ilike '%blood pressure%'", Long.class);
        assertThat(leaked).isZero();
    }

    @Test
    void trustedLocalContactMustHaveAgreed() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Map<String, Object> c = new HashMap<>();
        c.put("name", "Verma ji (neighbour)");
        c.put("phone", "+919811111111");
        c.put("relationship", "Neighbour");
        c.put("trustedLocalContact", true);
        c.put("hasKeyAccess", true);
        c.put("contactHasAgreed", false);
        perform(son, post("/api/v1/seniors/" + senior + "/emergency-contacts"), c)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTACT_AGREEMENT_REQUIRED"));
        c.put("contactHasAgreed", true);
        perform(son, post("/api/v1/seniors/" + senior + "/emergency-contacts"), c)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.consentObtainedAt").exists());
        perform(son, get("/api/v1/seniors/" + senior + "/emergency-contacts")).andExpect(jsonPath("$.length()").value(1));
    }

    private String invite(Session inviter, UUID senior, String email, boolean health) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        body.put("relationship", "DAUGHTER");
        body.put("canViewHealth", health);
        String resp = perform(inviter, post("/api/v1/seniors/" + senior + "/invitations"), body)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(resp, "$.token");
    }
}
