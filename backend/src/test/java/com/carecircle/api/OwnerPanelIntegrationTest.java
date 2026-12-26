package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** The owner's panel: counts, account lists, blocking and deleting for good. */
class OwnerPanelIntegrationTest extends IntegrationTestBase {
    static final double LAT = 26.9124, LNG = 75.7873;

    Session owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = staff(Role.ADMIN, StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY);
    }

    @Test
    void ownerSeesCountsAndSearchableLists() throws Exception {
        Session son = registerFamily("Rohit Verma", "rohit@example.com");
        createSenior(son);
        registerFamily("Meena 100% Shah", "meena@example.com");
        helper("Imran Shaikh", null);
        UUID hospital = helper("Desk Person", "City Hospital");
        verify(hospital);

        perform(owner, get("/api/v1/admin/overview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.families").value(2)).andExpect(jsonPath("$.parents").value(1))
                .andExpect(jsonPath("$.helpers").value(1)).andExpect(jsonPath("$.helpersPending").value(1))
                .andExpect(jsonPath("$.hospitals").value(1)).andExpect(jsonPath("$.hospitalsVerified").value(1))
                .andExpect(jsonPath("$.team").value(1)).andExpect(jsonPath("$.newThisWeek").value(5));

        list("FAMILY", "").andExpect(jsonPath("$.total").value(2));
        // Found by the parent's name too, and % is an ordinary character.
        list("FAMILY", "ramesh").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].fullName").value("Rohit Verma"))
                .andExpect(jsonPath("$.items[0].parents[0].name").value("Ramesh Sharma"));
        list("FAMILY", "100%").andExpect(jsonPath("$.total").value(1));
        list("HOSPITAL", "city").andExpect(jsonPath("$.items[0].helper.organisationName").value("City Hospital"))
                .andExpect(jsonPath("$.items[0].helper.verificationStatus").value("VERIFIED"));
        list("TEAM", "").andExpect(jsonPath("$.items[0].self").value(true));
        perform(owner, get("/api/v1/admin/accounts").param("kind", "HELPER").param("show", "PENDING")).andExpect(jsonPath("$.total").value(1));
        perform(owner, get("/api/v1/admin/accounts").param("kind", "x' or 1=1")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheOwnerCanSeeOrDeleteAccounts() throws Exception {
        Session son = registerFamily("Rohit Verma", "rohit@example.com");
        Session agent = staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY);
        for (Session s : List.of(son, agent)) {
            perform(s, get("/api/v1/admin/overview")).andExpect(status().isForbidden());
            perform(s, get("/api/v1/admin/accounts").param("kind", "FAMILY")).andExpect(status().isForbidden());
            perform(s, get("/api/v1/admin/accounts/" + son.userId() + "/deletion")).andExpect(status().isForbidden());
            delete(s, son.userId(), List.of(), 403);
        }
        delete(owner, owner.userId(), List.of(), 400);
        delete(owner, UUID.randomUUID(), List.of(), 404);
        login("rohit@example.com", PASSWORD);
    }

    @Test
    void deletingTheOnlyFamilyMemberErasesTheParentTooButOnlyOnceTheOwnerWasShownThat() throws Exception {
        Session son = registerFamily("Rohit Verma", "rohit@example.com");
        UUID parent = createSenior(son);
        perform(son, put("/api/v1/seniors/" + parent + "/health-profile"), Map.of("conditionsSummary", "Diabetes")).andExpect(status().isOk());
        consent(parent);
        String phone = jdbc.queryForObject("select phone_e164 from elderly_profiles where id = ?", String.class, parent);

        perform(owner, get("/api/v1/admin/accounts/" + son.userId() + "/deletion")).andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers").isEmpty()).andExpect(jsonPath("$.parentsErased[0].name").value("Ramesh Sharma"));
        delete(owner, son.userId(), List.of(), 409);
        login("rohit@example.com", PASSWORD);

        delete(owner, son.userId(), List.of(parent), 204);

        perform(son, get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", "rohit@example.com", "password", PASSWORD)))).andExpect(status().isUnauthorized());
        assertThat(count("health_profiles")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from users where full_name like 'Rohit%' or email like 'rohit%'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from elderly_profiles where full_name like 'Ramesh%' or phone_e164 = ? or access_notes is not null",
                Long.class, phone)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from wellness_checkins where state = 'SCHEDULED'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from call_schedules where enabled", Long.class)).isZero();
        list("FAMILY", "").andExpect(jsonPath("$.total").value(0));
        assertThat(auditCount("ACCOUNT_DELETED")).isEqualTo(1);
        assertThat(auditCount("SENIOR_ERASED")).isEqualTo(1);
        delete(owner, son.userId(), List.of(), 404);

        // The same email and the same parent's number can start again.
        Session again = registerFamily("Rohit Verma", "rohit@example.com");
        perform(again, post("/api/v1/seniors"), seniorPayload(phone)).andExpect(status().isCreated());
    }

    @Test
    void aParentWithAnotherFamilyMemberIsHandedOverNotErased() throws Exception {
        Session son = registerFamily("Rohit Verma", "rohit@example.com");
        UUID parent = createSenior(son);
        Session daughter = registerFamily("Asha Verma", "asha@example.com");
        String invite = perform(son, post("/api/v1/seniors/" + parent + "/invitations"),
                Map.of("email", "asha@example.com", "relationship", "DAUGHTER")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        perform(daughter, post("/api/v1/invitations/accept"), Map.of("token", JsonPath.read(invite, "$.token"))).andExpect(status().isOk());

        perform(owner, get("/api/v1/admin/accounts/" + son.userId() + "/deletion"))
                .andExpect(jsonPath("$.parentsErased").isEmpty()).andExpect(jsonPath("$.handOvers[0].newPrimaryName").value("Asha Verma"));
        delete(owner, son.userId(), List.of(), 204);

        perform(daughter, get("/api/v1/seniors/" + parent)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Ramesh Sharma")).andExpect(jsonPath("$.myAccess.isPrimary").value(true))
                .andExpect(jsonPath("$.myAccess.canManageFamily").value(true)).andExpect(jsonPath("$.myAccess.canViewHealth").value(false));
        perform(daughter, get("/api/v1/seniors/" + parent + "/family")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void aHelperOnTheWayCannotBeBlockedOrDeletedUntilTheyAreFree() throws Exception {
        Session person = registerFamily("Kamla Devi", "kamla@example.com");
        UUID helperUser = onDutyHelper("Imran Shaikh", "imran@example.com");
        Session helper = login("imran@example.com", PASSWORD);
        String sos = perform(person, post("/api/v1/sos"), Map.of("need", "ANYONE", "latitude", LAT, "longitude", LNG))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String offer = JsonPath.read(perform(helper, get("/api/v1/responder/sos")).andReturn().getResponse().getContentAsString(), "$[0].id");
        perform(helper, post("/api/v1/responder/sos/" + offer + "/accept"), Map.of()).andExpect(status().isOk());

        perform(owner, get("/api/v1/admin/accounts/" + helperUser + "/deletion")).andExpect(jsonPath("$.blockers.length()").value(1));
        delete(owner, helperUser, List.of(), 409);
        delete(owner, person.userId(), List.of(), 409);
        perform(owner, patch("/api/v1/admin/users/" + helperUser + "/status"), Map.of("status", "SUSPENDED", "reason", "x")).andExpect(status().isConflict());
        perform(helper, get("/api/v1/me")).andExpect(status().isOk());

        perform(person, post("/api/v1/sos/" + JsonPath.read(sos, "$.id") + "/cancel"), Map.of()).andExpect(status().isOk());
        delete(owner, helperUser, List.of(), 204);
        assertThat(jdbc.queryForObject("select count(*) from responders where latitude is not null or available or phone_e164 <> '+10000000'", Long.class)).isZero();
        perform(owner, get("/api/v1/admin/responders")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aDeletedHelpersOpenRequestIsClosedAndCannotBeAccepted() throws Exception {
        Session person = registerFamily("Kamla Devi", "kamla@example.com");
        UUID helperUser = onDutyHelper("Imran Shaikh", "imran@example.com");
        perform(person, post("/api/v1/sos"), Map.of("need", "ANYONE", "latitude", LAT, "longitude", LNG)).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select status from sos_offers", String.class)).isEqualTo("OFFERED");
        delete(owner, helperUser, List.of(), 204);
        assertThat(jdbc.queryForObject("select status from sos_offers", String.class)).isEqualTo("DECLINED");
    }

    @Test
    void anOpenAlertAboutTheParentStopsDeletion() throws Exception {
        Session son = registerFamily("Rohit Verma", "rohit@example.com");
        UUID parent = createSenior(son);
        jdbc.update("insert into incidents (id, reference, elderly_profile_id, category, priority, trigger_source) values (?, 'INC-1', ?, 'REPORTED_FALL', 'HIGH', 'STAFF')",
                UUID.randomUUID(), parent);
        perform(owner, get("/api/v1/admin/accounts/" + son.userId() + "/deletion"))
                .andExpect(jsonPath("$.blockers[0].text").value(org.hamcrest.Matchers.containsString("INC-1")));
        delete(owner, son.userId(), List.of(parent), 409);
    }

    // ---------- helpers ----------

    private org.springframework.test.web.servlet.ResultActions list(String kind, String q) throws Exception {
        return perform(owner, get("/api/v1/admin/accounts").param("kind", kind).param("q", q)).andExpect(status().isOk());
    }

    private void delete(Session by, UUID id, List<UUID> parents, int expected) throws Exception {
        perform(by, post("/api/v1/admin/accounts/" + id + "/deletion"), Map.of("reason", "Asked us to", "parentsErased", parents))
                .andExpect(status().is(expected));
    }

    private long count(String table) { return jdbc.queryForObject("select count(*) from " + table, Long.class); }

    private void consent(UUID parent) throws Exception {
        perform(owner, post("/api/v1/seniors/" + parent + "/consents"), Map.of("purpose", "SCHEDULED_CALLS", "status", "GRANTED",
                "grantedByType", "SENIOR", "method", "VERBAL_CALL", "evidenceRef", "call-1")).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from wellness_checkins where state = 'SCHEDULED'", Long.class)).isPositive();
    }

    /** Returns the responder id. */
    private UUID helper(String name, String organisation) throws Exception { return signUp(name, organisation, UUID.randomUUID() + "@example.com"); }

    private UUID signUp(String name, String organisation, String email) throws Exception {
        var body = new java.util.HashMap<String, Object>(Map.of("fullName", name, "email", email, "phone", nextPhone(), "password", PASSWORD,
                "city", "Jaipur", "kind", organisation == null ? "PERSON" : "HOSPITAL", "hasVehicle", true));
        body.put("organisationName", organisation);
        mvc.perform(post("/api/v1/auth/register-responder").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated());
        return jdbc.queryForObject("select r.id from responders r join users u on u.id = r.user_id where u.email = ?", UUID.class, email);
    }

    private void verify(UUID responder) throws Exception {
        perform(owner, post("/api/v1/admin/responders/" + responder + "/verification"), Map.of("status", "VERIFIED", "note", "Papers seen")).andExpect(status().isOk());
    }

    private UUID onDutyHelper(String name, String email) throws Exception {
        UUID responder = signUp(name, null, email);
        verify(responder);
        Session s = login(email, PASSWORD);
        perform(s, put("/api/v1/responder/me/location"), Map.of("latitude", LAT + 0.005, "longitude", LNG, "accuracyM", 10)).andExpect(status().isOk());
        perform(s, put("/api/v1/responder/me/availability"), Map.of("available", true)).andExpect(status().isOk());
        return s.userId();
    }
}
