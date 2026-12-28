package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.incidents.IncidentService;
import com.carecircle.api.jobs.JobRunner;
import com.carecircle.api.notifications.EmailSender;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Stage 4 of the escalation engine: nearest verified responder. Brief scenarios 8, 9, 10, 13. */
class DispatchIntegrationTest extends IntegrationTestBase {
    // The senior's home in Jaipur. 1/111.195 degrees of latitude ≈ 1 km north.
    static final double HOME_LAT = 26.9124, HOME_LNG = 75.7873;
    static final double KM = 1 / 111.195;

    @Autowired JobRunner runner;
    @Autowired IncidentService incidents;
    @MockitoBean EmailSender email;

    Session son;
    Session admin;
    UUID senior;

    @BeforeEach
    void setUp() throws Exception {
        son = registerFamily("Amit", "amit@example.com");
        senior = createSeniorAt(son, HOME_LAT, HOME_LNG);
        admin = staff(Role.ADMIN, StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY);
        consent("SCHEDULED_CALLS");
        consent("RESPONDER_VISITS");
    }

    @Test
    void nearestVerifiedOnDutyResponderWithAFreshLocationIsAskedFirst() throws Exception {
        Responder near = responder("Ravi Kumar", 0.8, true, true);
        responder("Sunita Devi", 2.0, true, true);
        responder("Pending Person", 0.3, false, false);   // not verified (cannot go on duty)
        responder("Off Duty", 0.2, true, false);          // verified but not on duty
        Responder stale = responder("Stale Location", 0.1, true, true);
        jdbc.update("update responders set location_updated_at = location_updated_at - interval '13 hours' where id = ?", stale.id);
        responder("Far Away", 12.0, true, true);          // beyond the 10 km maximum

        String incident = requestVisit();
        List<Map<String, Object>> offers = offers(incident);
        assertThat(offers).hasSize(1);
        assertThat(offers.get(0).get("responderName")).isEqualTo("Ravi Kumar");
        assertThat(offers.get(0).get("status")).isEqualTo("OFFERED");
        assertThat((Integer) offers.get(0).get("distanceMeters")).isBetween(780, 820);

        // Before accepting: area and distance only. No address, no name.
        String v = visits(near);
        assertThat((String) JsonPath.read(v, "$[0].status")).isEqualTo("OFFERED");
        assertThat((Object) JsonPath.read(v, "$[0].addressLine1")).isNull();
        assertThat((Object) JsonPath.read(v, "$[0].seniorName")).isNull();
        assertThat((String) JsonPath.read(v, "$[0].reason")).isEqualTo("Their family asked for someone to check on them");

        // The family sees a short name and no phone number.
        String famView = perform(son, get("/api/v1/incidents/" + incident)).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(famView, "$.dispatch[0].responderName")).isEqualTo("Ravi K.");
        assertThat((Object) JsonPath.read(famView, "$.dispatch[0].responderPhone")).isNull();
    }

    @Test
    void selfHarmWordsAlertPeopleButNeverSendAHelperByThemselves() throws Exception {
        Responder near = responder("Ravi Kumar", 0.8, true, true);
        sayOnACall("I want to kill myself");
        String list = perform(son, get("/api/v1/seniors/" + senior + "/incidents")).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(list, "$[*].category")).containsExactly("UNUSUAL_DISTRESS");
        assertThat((String) JsonPath.read(list, "$[0].priority")).isEqualTo("CRITICAL");
        assertThat((String) JsonPath.read(list, "$[0].status")).isEqualTo("ESCALATED"); // care team has it at once
        String inbox = perform(son, get("/api/v1/me/notifications")).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(inbox, "$[0].body")).contains("call them now").doesNotContain("kill");

        String incident = JsonPath.read(list, "$[0].id");
        assertThat(offers(incident)).isEmpty();
        assertThat(visits(near)).isEqualTo("[]");
        assertThat(timeline(incident)).contains("HELPER_NOT_SENT_AUTOMATICALLY");

        // People can still decide that someone should go.
        perform(admin, post("/api/v1/incidents/" + incident + "/dispatch/retry"), Map.of()).andExpect(status().isOk());
        assertThat(offers(incident)).hasSize(1);
    }

    @Test
    void aFallSaidTogetherWithSelfHarmWordsStillSendsAHelper() throws Exception {
        responder("Ravi Kumar", 0.8, true, true);
        sayOnACall("I just fell in the bathroom and I don\u2019t want to live");
        String list = perform(son, get("/api/v1/seniors/" + senior + "/incidents")).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(list, "$[*].category")).containsExactlyInAnyOrder("UNUSUAL_DISTRESS", "REPORTED_FALL");
        List<String> fall = JsonPath.read(list, "$[?(@.category=='REPORTED_FALL')].id");
        assertThat(offers(fall.get(0))).hasSize(1);
    }

    private void sayOnACall(String words) throws Exception {
        perform(admin, post("/api/v1/simulator/checkins"), Map.of("seniorId", senior.toString(), "slot", "MORNING")).andExpect(status().isOk());
        List<String> calls = JsonPath.read(perform(admin, get("/api/v1/simulator/calls")).andReturn().getResponse().getContentAsString(), "$[*].callId");
        String path = "/api/v1/simulator/calls/" + calls.get(0);
        perform(admin, post(path + "/events"), Map.of("event", "ANSWERED")).andExpect(status().isOk());
        perform(admin, post(path + "/conversation"), Map.of()).andExpect(status().isOk());
        perform(admin, post(path + "/say"), Map.of("text", words)).andExpect(status().isOk());
    }

    // Scenario 9 variant: no answer in time → the next nearest is asked.
    @Test
    void noAnswerInTimeMovesToTheNextNearest() throws Exception {
        responder("Ravi Kumar", 0.8, true, true);
        responder("Sunita Devi", 2.0, true, true);
        String incident = requestVisit();
        clock.advance(Duration.ofSeconds(181));
        runner.runOnce();
        List<Map<String, Object>> offers = offers(incident);
        assertThat(offers).extracting(o -> o.get("responderName") + ":" + o.get("status"))
                .containsExactly("Ravi Kumar:EXPIRED", "Sunita Devi:OFFERED");
        assertThat(timeline(incident)).contains("DISPATCH_NO_ANSWER");
    }

    // Scenario 9: responder rejects → the next nearest is asked at once, without waiting for the timer.
    @Test
    void declineAsksTheNextNearestImmediately() throws Exception {
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        responder("Sunita Devi", 2.0, true, true);
        String incident = requestVisit();
        String offer = firstVisitId(ravi);
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/decline"), Map.of("reason", "At work")).andExpect(status().isOk());
        assertThat(offers(incident)).extracting(o -> o.get("responderName") + ":" + o.get("status"))
                .containsExactly("Ravi Kumar:DECLINED", "Sunita Devi:OFFERED");
        // The old timer firing later must not disturb the new round.
        clock.advance(Duration.ofSeconds(100));
        runner.runOnce();
        assertThat(offers(incident).get(1).get("status")).isEqualTo("OFFERED");
    }

    // Scenario 8: accept → address revealed, family told, arrive, safe and well → resolved. Address hidden afterwards.
    @Test
    void acceptArriveSafeAndWellResolvesTheIncident() throws Exception {
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        String incident = requestVisit();
        String offer = firstVisitId(ravi);
        String accepted = perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/accept")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(accepted, "$.addressLine1")).isEqualTo("12 Gandhi Nagar");
        assertThat((String) JsonPath.read(accepted, "$.seniorName")).isEqualTo("Sharma ji");
        assertThat((String) JsonPath.read(accepted, "$.emergencyNote")).contains("not medical help").contains("112");
        assertThat(jdbc.queryForObject("select count(*) from notifications where recipient_user_id = ? and kind like 'RESPONDER_ON_THE_WAY%'",
                Integer.class, son.userId())).isGreaterThan(0);

        // Not complete before arriving: an accepted request is not a visit.
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/complete"), Map.of("outcome", "SAFE_AND_WELL"))
                .andExpect(status().isConflict());
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/arrive")).andExpect(status().isOk());
        String done = perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/complete"), Map.of("outcome", "SAFE_AND_WELL"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(done, "$.addressLine1")).isNull();
        assertThat(jdbc.queryForObject("select status || ':' || resolution_outcome from incidents where id = ?::uuid", String.class, incident))
                .isEqualTo("RESOLVED:SAFE_CONFIRMED_BY_RESPONDER");
    }

    // Scenario 13 for dispatch: two responders accept the same emergency at the same moment → exactly one goes.
    @Test
    void twoSimultaneousAcceptsOnlyOneWins() throws Exception {
        Responder a = responder("Ravi Kumar", 0.8, true, true);
        Responder b = responder("Sunita Devi", 1.0, true, true);
        UUID incident = incidents.open(senior, "EXPLICIT_HELP_REQUEST", "CRITICAL", "STAFF", null, null, admin.userId());
        assertThat(offers(incident.toString())).hasSize(2); // possible emergency: 2 asked at once
        String offerA = firstVisitId(a), offerB = firstVisitId(b);

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (Object[] x : new Object[][] {{a, offerA}, {b, offerB}}) {
                Responder r = (Responder) x[0];
                String offer = (String) x[1];
                results.add(pool.submit(() -> {
                    go.await();
                    return perform(r.s, post("/api/v1/responder/visits/" + offer + "/accept")).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : results) codes.add(f.get());
            assertThat(codes).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from responder_assignments where incident_id = ? and status = 'ACCEPTED'",
                Integer.class, incident)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from responder_assignments where incident_id = ? and status = 'CANCELLED'",
                Integer.class, incident)).isEqualTo(1);
    }

    // Scenario 10: responder reaches the wrong address → not sent to the next person; care team fixes the address.
    @Test
    void wrongAddressStopsDispatchUntilTheCareTeamSearchesAgain() throws Exception {
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        responder("Sunita Devi", 2.0, true, true);
        String incident = requestVisit();
        String offer = firstVisitId(ravi);
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/accept")).andExpect(status().isOk());
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/arrive")).andExpect(status().isOk());
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/complete"), Map.of("outcome", "WRONG_ADDRESS"))
                .andExpect(status().isBadRequest()); // a note is required
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/complete"),
                Map.of("outcome", "WRONG_ADDRESS", "note", "House 12 is a shop; nobody knows Sharma ji")).andExpect(status().isOk());
        assertThat(dispatchStatus(incident)).isEqualTo("ADDRESS_PROBLEM");
        assertThat(offers(incident)).hasSize(1);
        assertThat(incidentStatus(incident)).isEqualTo("ESCALATED");

        perform(admin, post("/api/v1/incidents/" + incident + "/dispatch/retry")).andExpect(status().isOk());
        assertThat(offers(incident)).extracting(o -> o.get("responderName") + ":" + o.get("status"))
                .containsExactly("Ravi Kumar:COMPLETED", "Sunita Devi:OFFERED");
    }

    @Test
    void nobodyAtTheDoorRaisesToCriticalForTheCareTeam() throws Exception {
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        String incident = requestVisit();
        String offer = firstVisitId(ravi);
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/accept")).andExpect(status().isOk());
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/arrive")).andExpect(status().isOk());
        perform(ravi.s, post("/api/v1/responder/visits/" + offer + "/complete"),
                Map.of("outcome", "NO_ANSWER_AT_DOOR", "note", "Knocked for 5 minutes, lights off")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select priority from incidents where id = ?::uuid", String.class, incident)).isEqualTo("CRITICAL");
        assertThat(incidentStatus(incident)).isEqualTo("ESCALATED");
    }

    @Test
    void nobodyNearbyHandsToTheCareTeam() throws Exception {
        responder("Far Away", 15.0, true, true);
        String incident = requestVisit();
        assertThat(offers(incident)).isEmpty();
        assertThat(dispatchStatus(incident)).isEqualTo("NO_RESPONDER");
        assertThat(timeline(incident)).contains("DISPATCH_NO_RESPONDER");
    }

    @Test
    void afterAllRoundsWithoutAnAnswerTheCareTeamTakesOver() throws Exception {
        for (int i = 1; i <= 5; i++) responder("Person " + i, i * 0.5, true, true);
        String incident = requestVisit();
        for (int round = 0; round < 4; round++) {
            clock.advance(Duration.ofSeconds(181));
            runner.runOnce();
        }
        assertThat(offers(incident)).hasSize(4);              // maxWaves = 4, one per round
        assertThat(dispatchStatus(incident)).isEqualTo("NO_RESPONDER");
        assertThat(timeline(incident)).contains("DISPATCH_EXHAUSTED");
    }

    @Test
    void noVisitWithoutTheSeniorsConsentOrAHomeLocation() throws Exception {
        responder("Ravi Kumar", 0.8, true, true);
        Map<String, Object> m = consentBody("RESPONDER_VISITS");
        m.put("status", "WITHDRAWN");
        perform(admin, post("/api/v1/seniors/" + senior + "/consents"), m).andExpect(status().isCreated());
        String incident = requestVisit();
        assertThat(offers(incident)).isEmpty();
        assertThat(dispatchStatus(incident)).isEqualTo("NOT_ALLOWED");

        UUID other = createSeniorAt(son, null, null);
        for (String p : List.of("SCHEDULED_CALLS", "RESPONDER_VISITS")) {
            perform(admin, post("/api/v1/seniors/" + other + "/consents"), consentBody(p)).andExpect(status().isCreated());
        }
        String body = perform(son, post("/api/v1/seniors/" + other + "/incidents/visit-request"), Map.of("note", "Please check"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(body, "$.dispatchStatus")).isEqualTo("NO_LOCATION");
    }

    @Test
    void familyConfirmingSafeCancelsTheOpenRequest() throws Exception {
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        UUID incident = incidents.open(senior, "REPEATED_UNANSWERED", "MEDIUM", "CHECKIN_ENGINE", null, null, null);
        clock.advance(Duration.ofMinutes(21)); // nobody in the family answered → care team + dispatch
        runner.runOnce();
        assertThat(offers(incident.toString())).hasSize(1);
        perform(son, post("/api/v1/incidents/" + incident + "/family-response"), Map.of("action", "CONTACTED_SAFE")).andExpect(status().isOk());
        assertThat(offers(incident.toString()).get(0).get("status")).isEqualTo("CANCELLED");
        perform(ravi.s, post("/api/v1/responder/visits/" + firstVisitId(ravi) + "/accept")).andExpect(status().isConflict());
    }

    @Test
    void accessRules() throws Exception {
        Responder pending = responder("Pending Person", 0.3, false, false);
        perform(pending.s, put("/api/v1/responder/me/availability"), Map.of("available", true)).andExpect(status().isConflict());
        perform(son, get("/api/v1/responder/visits")).andExpect(status().isForbidden());
        perform(pending.s, get("/api/v1/admin/responders")).andExpect(status().isForbidden());
        Session opsNoVerify = staff(Role.OPS_AGENT);
        perform(opsNoVerify, post("/api/v1/admin/responders/" + pending.id + "/verification"),
                Map.of("status", "VERIFIED", "note", "ok")).andExpect(status().isForbidden());
        // A responder can't act on someone else's offer.
        Responder ravi = responder("Ravi Kumar", 0.8, true, true);
        responder("Sunita Devi", 1.0, true, true);
        UUID incident = incidents.open(senior, "EXPLICIT_HELP_REQUEST", "CRITICAL", "STAFF", null, null, admin.userId());
        String raviOffer = firstVisitId(ravi);
        Responder sunita = new Responder(null, login("sunita.devi@example.com", PASSWORD));
        perform(sunita.s, post("/api/v1/responder/visits/" + raviOffer + "/accept")).andExpect(status().isNotFound());
        assertThat(incident).isNotNull();
    }

    // ---------- helpers ----------

    record Responder(UUID id, Session s) {}

    Responder responder(String name, double kmNorth, boolean verified, boolean onDuty) throws Exception {
        String emailAddr = name.toLowerCase().replace(' ', '.') + "@example.com";
        Map<String, Object> reg = Map.of("fullName", name, "email", emailAddr, "phone", nextPhone(), "password", PASSWORD, "city", "Jaipur");
        String body = mvc.perform(post("/api/v1/auth/register-responder").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(reg))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Session s = new Session(UUID.fromString(JsonPath.read(body, "$.user.id")), JsonPath.read(body, "$.accessToken"),
                JsonPath.read(body, "$.refreshToken"), emailAddr);
        perform(s, put("/api/v1/responder/me/location"), Map.of("latitude", HOME_LAT + kmNorth * KM, "longitude", HOME_LNG, "accuracyM", 20))
                .andExpect(status().isOk());
        String me = perform(s, get("/api/v1/responder/me")).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(me, "$.id"));
        if (verified) {
            perform(admin, post("/api/v1/admin/responders/" + id + "/verification"), Map.of("status", "VERIFIED", "note", "Aadhaar + police check seen"))
                    .andExpect(status().isOk());
        }
        if (onDuty) perform(s, put("/api/v1/responder/me/availability"), Map.of("available", true)).andExpect(status().isOk());
        return new Responder(id, s);
    }

    UUID createSeniorAt(Session s, Double lat, Double lng) throws Exception {
        Map<String, Object> m = seniorPayload(nextPhone());
        @SuppressWarnings("unchecked") Map<String, Object> address = new HashMap<>((Map<String, Object>) m.get("address"));
        if (lat != null) {
            address.put("latitude", BigDecimal.valueOf(lat));
            address.put("longitude", BigDecimal.valueOf(lng));
        }
        address.put("locality", "Gandhi Nagar");
        m.put("address", address);
        String body = perform(s, post("/api/v1/seniors"), m).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    Map<String, Object> consentBody(String purpose) {
        Map<String, Object> m = new HashMap<>();
        m.put("purpose", purpose);
        m.put("status", "GRANTED");
        m.put("grantedByType", "SENIOR");
        m.put("method", "VERBAL_CALL");
        m.put("evidenceRef", "test-call");
        return m;
    }

    void consent(String purpose) throws Exception {
        perform(admin, post("/api/v1/seniors/" + senior + "/consents"), consentBody(purpose)).andExpect(status().isCreated());
    }

    String requestVisit() throws Exception {
        String body = perform(son, post("/api/v1/seniors/" + senior + "/incidents/visit-request"), Map.of("note", "Not picking up"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.incident.id");
    }

    List<Map<String, Object>> offers(String incident) throws Exception {
        String body = perform(admin, get("/api/v1/incidents/" + incident)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.dispatch");
    }

    String visits(Responder r) throws Exception {
        return perform(r.s, get("/api/v1/responder/visits")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    String firstVisitId(Responder r) throws Exception {
        return JsonPath.read(visits(r), "$[0].id");
    }

    String timeline(String incident) throws Exception {
        return perform(admin, get("/api/v1/incidents/" + incident)).andReturn().getResponse().getContentAsString();
    }

    String dispatchStatus(String incident) {
        return jdbc.queryForObject("select dispatch_status from incidents where id = ?::uuid", String.class, incident);
    }

    String incidentStatus(String incident) {
        return jdbc.queryForObject("select status from incidents where id = ?::uuid", String.class, incident);
    }
}
