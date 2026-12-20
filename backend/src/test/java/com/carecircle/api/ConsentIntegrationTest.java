package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.consent.ConsentPurpose;
import com.carecircle.api.consent.ConsentService;
import com.carecircle.api.identity.Role;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ConsentIntegrationTest extends IntegrationTestBase {
    @Autowired ConsentService consentService;

    private Map<String, Object> consent(String purpose, String status) {
        Map<String, Object> m = new HashMap<>();
        m.put("purpose", purpose);
        m.put("status", status);
        m.put("grantedByType", "SENIOR");
        m.put("method", "VERBAL_CALL");
        m.put("evidenceRef", "ops-call-2026-12-20-001");
        m.put("scriptVersion", "consent-hi-v1");
        return m;
    }

    @Test
    void familyCannotRecordConsentOnSeniorsBehalf() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        perform(son, post("/api/v1/seniors/" + senior + "/consents"), consent("SCHEDULED_CALLS", "GRANTED"))
                .andExpect(status().isForbidden());
        perform(son, get("/api/v1/seniors/" + senior))
                .andExpect(jsonPath("$.status").value("PENDING_CONSENT"));
    }

    @Test
    void grantingCallConsentActivatesAndWithdrawingPauses() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Session ops = staff(Role.OPS_AGENT);
        assertThat(consentService.isGranted(senior, ConsentPurpose.SCHEDULED_CALLS)).isFalse();

        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), consent("SCHEDULED_CALLS", "GRANTED"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seniorStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.current[?(@.purpose=='SCHEDULED_CALLS')].status").value("GRANTED"))
                .andExpect(jsonPath("$.current[?(@.purpose=='CALL_RECORDING')].status").value("NOT_RECORDED"));
        assertThat(consentService.isGranted(senior, ConsentPurpose.SCHEDULED_CALLS)).isTrue();

        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), consent("SCHEDULED_CALLS", "WITHDRAWN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seniorStatus").value("PAUSED"))
                .andExpect(jsonPath("$.history.length()").value(2));
        assertThat(consentService.isGranted(senior, ConsentPurpose.SCHEDULED_CALLS)).isFalse();

        // Family can see the consent state, including the withdrawal.
        perform(son, get("/api/v1/seniors/" + senior + "/consents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current[?(@.purpose=='SCHEDULED_CALLS')].status").value("WITHDRAWN"));
        assertThat(auditCount("SENIOR_STATUS_CHANGED")).isEqualTo(2);
        assertThat(auditCount("CONSENT_RECORDED")).isEqualTo(2);
    }

    @Test
    void otherPurposesDoNotActivateCalls() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Session ops = staff(Role.OPS_AGENT);
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), consent("HEALTH_DATA", "GRANTED"))
                .andExpect(jsonPath("$.seniorStatus").value("PENDING_CONSENT"));
    }

    @Test
    void guardianConsentRequiresGuardianNameAndEvidenceIsMandatory() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Session ops = staff(Role.OPS_AGENT);
        Map<String, Object> g = consent("SCHEDULED_CALLS", "GRANTED");
        g.put("grantedByType", "LEGAL_GUARDIAN");
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), g)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GUARDIAN_NAME_REQUIRED"));

        Map<String, Object> noEvidence = consent("SCHEDULED_CALLS", "GRANTED");
        noEvidence.remove("evidenceRef");
        perform(ops, post("/api/v1/seniors/" + senior + "/consents"), noEvidence)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void auditLogIsAdminOnly() throws Exception {
        Session son = registerFamily("Amit", "amit@example.com");
        UUID senior = createSenior(son);
        Session ops = staff(Role.OPS_AGENT);
        Session admin = staff(Role.ADMIN);
        perform(ops, get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
        perform(son, get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
        perform(admin, get("/api/v1/admin/audit-logs?seniorId=" + senior))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("SENIOR_CREATED"))
                .andExpect(jsonPath("$[0].requestId").isNotEmpty());
    }
}
