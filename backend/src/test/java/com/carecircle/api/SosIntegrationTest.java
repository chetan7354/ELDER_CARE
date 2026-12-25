package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.jobs.JobRunner;
import com.carecircle.api.notifications.EmailSender;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** One-tap emergency booking: a person, or a parent's phone, asks; the first nearby verified helper or hospital comes. */
class SosIntegrationTest extends IntegrationTestBase {
    static final double LAT = 26.9124, LNG = 75.7873;
    static final double KM = 1 / 111.195;

    @Autowired JobRunner runner;
    @MockitoBean EmailSender email;

    Session user;
    Session admin;

    @BeforeEach
    void setUp() throws Exception {
        user = registerFamily("Kamla Devi", "kamla@example.com");
        admin = staff(Role.ADMIN, StaffPermission.HEALTH_DATA, StaffPermission.RESPONDER_VERIFY);
    }

    // ---------- booking for yourself ----------

    @Test
    void oneTapAsksNearbyPeopleAndAHospitalTogetherAndTheFirstToAcceptComes() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, true);
        Helper sunita = person("Sunita Devi", 1.5, false);
        Helper hospital = hospital("City Hospital", 6);
        Helper unverified = signUp("Pending Person", null, 0.1, false);

        String sos = start("ANYONE");
        assertThat((String) JsonPath.read(sos, "$.status")).isEqualTo("SEARCHING");
        assertThat((Integer) JsonPath.read(sos, "$.askedPeople")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(sos, "$.askedHospitals")).isEqualTo(1);
        assertThat(jobs(unverified)).isEqualTo("[]");

        // Before accepting: how far and what is needed. Not who, not where, not their number.
        String offer = jobs(ravi);
        assertThat((String) JsonPath.read(offer, "$[0].status")).isEqualTo("OFFERED");
        assertThat((Integer) JsonPath.read(offer, "$[0].distanceMeters")).isBetween(780, 820);
        for (String hidden : List.of("personName", "latitude", "longitude", "contactPhone", "address", "safetyCode")) {
            assertThat((Object) JsonPath.read(offer, "$[0]." + hidden)).as(hidden).isNull();
        }

        String accepted = act(hospital, "accept", 200);
        assertThat((String) JsonPath.read(accepted, "$.personName")).isEqualTo("Kamla Devi");
        assertThat((Double) JsonPath.read(accepted, "$.latitude")).isEqualTo(LAT);
        assertThat((String) JsonPath.read(accepted, "$.contactPhone")).isEqualTo("+919812345678");

        String seen = view(sos);
        assertThat((String) JsonPath.read(seen, "$.status")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(seen, "$.helper.name")).isEqualTo("City Hospital");
        assertThat((Object) JsonPath.read(seen, "$.helper.latitude")).isNull(); // a building is not a moving ambulance
        assertThat((String) JsonPath.read(seen, "$.safetyCode")).isEqualTo(JsonPath.read(accepted, "$.safetyCode")).matches("[0-9]{4}");

        act(sunita, "accept", 409);
        assertThat((String) JsonPath.read(jobs(ravi), "$[0].status")).isEqualTo("TAKEN");
    }

    @Test
    void thePersonSeesTheHelperMovingUntilTheyArriveAndTheTripEndsAtTheHospital() throws Exception {
        Helper ravi = person("Ravi Kumar", 2.0, true);
        String sos = start("HOSPITAL_RIDE");
        act(ravi, "arrive", 409); // can't arrive without accepting
        act(ravi, "accept", 200);
        assertThat((Integer) JsonPath.read(view(sos), "$.helper.distanceMeters")).isBetween(1950, 2050);
        moveTo(ravi, 0.5);
        String near = view(sos);
        assertThat((Integer) JsonPath.read(near, "$.helper.distanceMeters")).isBetween(480, 520);
        assertThat((Object) JsonPath.read(near, "$.helper.latitude")).isNotNull();
        assertThat((String) JsonPath.read(near, "$.helper.name")).isEqualTo("Ravi K.");

        act(ravi, "arrive", 200);
        String there = view(sos);
        assertThat((String) JsonPath.read(there, "$.status")).isEqualTo("ARRIVED");
        assertThat((Object) JsonPath.read(there, "$.helper.latitude")).isNull(); // position shared only on the way
        perform(ravi.s, post(path(ravi, "to-hospital")), Map.of("hospitalName", "SMS Hospital")).andExpect(status().isOk());
        assertThat((String) JsonPath.read(view(sos), "$.hospitalName")).isEqualTo("SMS Hospital");
        String done = perform(ravi.s, post(path(ravi, "complete")), Map.of("outcome", "REACHED_HOSPITAL"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // Finished: the helper keeps no name, place or number.
        assertThat((Object) JsonPath.read(done, "$.personName")).isNull();
        assertThat((Object) JsonPath.read(done, "$.latitude")).isNull();
        assertThat((Object) JsonPath.read(done, "$.contactPhone")).isNull();
        String end = view(sos);
        assertThat((String) JsonPath.read(end, "$.status")).isEqualTo("COMPLETED");
        assertThat((String) JsonPath.read(end, "$.outcome")).isEqualTo("REACHED_HOSPITAL");
        assertThat((Object) JsonPath.read(end, "$.helper")).isNull();
    }

    @Test
    void needDecidesWhoIsAsked() throws Exception {
        Helper walker = person("Sunita Devi", 0.5, false);
        Helper driver = person("Ravi Kumar", 1.0, true);
        Helper hospital = hospital("City Hospital", 3);
        String ride = start("HOSPITAL_RIDE");
        assertThat(jobs(walker)).isEqualTo("[]");
        assertThat(jobs(driver)).contains("OFFERED");
        assertThat(jobs(hospital)).contains("OFFERED");
        cancel(ride);
        start("AMBULANCE");
        assertThat(jobs(walker)).isEqualTo("[]");
        assertThat((Integer) JsonPath.read(jobs(driver), "$.length()")).isEqualTo(1); // only the earlier ride request
        assertThat((Integer) JsonPath.read(jobs(hospital), "$.length()")).isEqualTo(2);
    }

    @Test
    void laterRoundsAskMorePeopleAndEarlierOnesCanStillAccept() throws Exception {
        List<Helper> people = new ArrayList<>();
        for (int i = 1; i <= 4; i++) people.add(person("Person " + (char) ('A' + i), i * 0.5, false));
        String sos = start("ANYONE");
        assertThat(jobs(people.get(3))).isEqualTo("[]"); // 3 nearest first
        tick(31);
        assertThat(jobs(people.get(3))).contains("OFFERED");
        // Someone who comes on duty while we search is asked too.
        Helper late = person("Late Comer", 0.3, false);
        tick(31);
        assertThat(jobs(late)).contains("OFFERED");
        act(people.get(0), "accept", 200);
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("ASSIGNED");
        tick(31); // the old timer must not disturb it
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("ASSIGNED");
    }

    @Test
    void nobodyInTimeIsSaidPlainlyAndALateAcceptOrASecondPressStillWorks() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, false);
        String sos = start("ANYONE");
        for (int i = 0; i < 21; i++) tick(31);
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("NO_HELPER");
        String again = start("ANYONE");
        assertThat((String) JsonPath.read(again, "$.id")).isEqualTo(JsonPath.read(sos, "$.id"));
        assertThat((String) JsonPath.read(again, "$.status")).isEqualTo("SEARCHING");
        for (int i = 0; i < 21; i++) tick(31);
        act(ravi, "accept", 200);
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("ASSIGNED");
    }

    @Test
    void whenTheHelperCantComeOrIsReplacedTheOthersAreAskedAgain() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, false);
        Helper sunita = person("Sunita Devi", 1.0, false);
        String sos = start("ANYONE");
        act(ravi, "accept", 200);
        act(ravi, "withdraw", 200);
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("SEARCHING");
        act(ravi, "accept", 409);
        act(sunita, "accept", 200);
        perform(user, post("/api/v1/sos/" + id(sos) + "/find-another")).andExpect(status().isOk());
        assertThat((String) JsonPath.read(jobs(sunita), "$[0].status")).isEqualTo("REPLACED");
        assertThat((Object) JsonPath.read(jobs(sunita), "$[0].latitude")).isNull();
        assertThat((String) JsonPath.read(view(sos), "$.status")).isEqualTo("SEARCHING");
    }

    @Test
    void simultaneousAcceptsAndPressesGiveExactlyOneHelperAndOneEmergency() throws Exception {
        Helper a = person("Ravi Kumar", 0.8, false);
        Helper b = person("Sunita Devi", 1.0, false);
        Map<String, Object> body = startBody("ANYONE");
        assertThat(together(4, i -> perform(user, post("/api/v1/sos"), body).andReturn().getResponse().getStatus())).containsOnly(201);
        assertThat(jdbc.queryForObject("select count(*) from sos_requests", Integer.class)).isEqualTo(1);
        String pa = path(a, "accept"), pb = path(b, "accept");
        assertThat(together(2, i -> perform(i == 0 ? a.s : b.s, post(i == 0 ? pa : pb)).andReturn().getResponse().getStatus()))
                .containsExactlyInAnyOrder(200, 409);
    }

    @Test
    void aPersonDoesOneJobAtATimeButAHospitalCanDoSeveral() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, false);
        Helper hospital = hospital("City Hospital", 2);
        Session other = registerFamily("Other Person", "other@example.com");
        Session third = registerFamily("Third Person", "third@example.com");
        start("ANYONE");
        perform(other, post("/api/v1/sos"), startBody("ANYONE")).andExpect(status().isCreated());
        List<String> open = JsonPath.read(jobs(ravi), "$[*].id");
        assertThat(open).hasSize(2);
        perform(ravi.s, post("/api/v1/responder/sos/" + open.get(0) + "/accept")).andExpect(status().isOk());
        perform(ravi.s, post("/api/v1/responder/sos/" + open.get(1) + "/accept")).andExpect(status().isConflict());
        perform(third, post("/api/v1/sos"), startBody("ANYONE")).andExpect(status().isCreated());
        assertThat((Integer) JsonPath.read(jobs(ravi), "$.length()")).isEqualTo(2); // busy: not asked for the third
        int ok = 0;
        for (String o : JsonPath.<List<String>>read(jobs(hospital), "$[?(@.status == 'OFFERED')].id")) {
            ok += perform(hospital.s, post("/api/v1/responder/sos/" + o + "/accept")).andReturn().getResponse().getStatus() == 200 ? 1 : 0;
        }
        assertThat(ok).isEqualTo(2);
    }

    @Test
    void withoutALocationTheRequestIsKeptAndStartsSearchingWhenThePhoneSendsIt() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, false);
        String sos = perform(user, post("/api/v1/sos"), Map.of("need", "ANYONE")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(sos, "$.status")).isEqualTo("NO_HELPER");
        assertThat((Object) JsonPath.read(sos, "$.latitude")).isNull();
        perform(user, put("/api/v1/sos/" + id(sos) + "/location"), Map.of("latitude", LAT, "longitude", LNG)).andExpect(status().isOk());
        assertThat(jobs(ravi)).contains("OFFERED");
    }

    // ---------- for a parent ----------

    @Test
    void theParentsOwnButtonNeedsNoLoginAlertsTheFamilyAndSendsHelpHome() throws Exception {
        Helper ravi = person("Ravi Kumar", 0.8, false);
        UUID senior = seniorAtHome();
        String token = JsonPath.read(perform(user, post("/api/v1/seniors/" + senior + "/sos-button")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        assertThat(jdbc.queryForObject("select count(*) from sos_buttons where token_hash = ?", Integer.class, token)).isZero(); // only a hash is kept

        // The phone could not get a location: go to the saved home.
        String pressed = button("start", Map.of("token", token, "need", "ANYONE"), 200);
        assertThat((String) JsonPath.read(pressed, "$.personName")).isEqualTo("Sharma ji");
        assertThat((String) JsonPath.read(pressed, "$.current.locationSource")).isEqualTo("HOME");
        String accepted = act(ravi, "accept", 200);
        assertThat((String) JsonPath.read(accepted, "$.address")).contains("12 Gandhi Nagar");
        assertThat((String) JsonPath.read(accepted, "$.accessNotes")).contains("Key with neighbour");

        // The family sees it live, and it is one critical alert with no second person sent by the older visit search.
        String fam = perform(user, get("/api/v1/sos/active")).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(fam, "$[0].helper.name")).isEqualTo("Ravi K.");
        assertThat(jdbc.queryForObject("select category || ':' || priority || ':' || trigger_source from incidents", String.class))
                .isEqualTo("SOS_BUTTON:CRITICAL:SENIOR_BUTTON");
        assertThat(jdbc.queryForObject("select count(*) from responder_assignments", Integer.class)).isZero();
        assertThat(jdbc.queryForList("select kind from notifications where recipient_user_id = ? and channel = 'IN_APP'", String.class, user.userId()))
                .anyMatch(k -> k.equals("SOS_STARTED")).anyMatch(k -> k.startsWith("SOS_ACCEPTED"));

        // Calls were never started for this parent; the dashboard must still say emergency.
        assertThat((String) JsonPath.read(perform(user, get("/api/v1/family/dashboard")).andReturn().getResponse().getContentAsString(), "$[0].safety.code"))
                .isEqualTo("EMERGENCY_IN_PROGRESS");

        act(ravi, "arrive", 200);
        perform(ravi.s, post(path(ravi, "complete")), Map.of("outcome", "HELPED_AT_PLACE", "note", "Helped up, sitting now")).andExpect(status().isOk());
        assertThat((String) JsonPath.read(button("view", Map.of("token", token), 200), "$.current.outcome")).isEqualTo("HELPED_AT_PLACE");
        assertThat(jdbc.queryForObject("select status from incidents", String.class)).isEqualTo("ESCALATED"); // a person confirms before closing

        // Pressing again while that alert is still open must alert the family again.
        button("start", Map.of("token", token, "need", "ANYONE"), 200);
        assertThat(jdbc.queryForObject("select count(*) from sos_requests", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("select kind from notifications where recipient_user_id = ? and channel = 'IN_APP'", String.class, user.userId()))
                .anyMatch(k -> k.startsWith("SOS_AGAIN"));
    }

    @Test
    void theButtonFollowsThePhoneUnlessItsPositionIsVague() throws Exception {
        UUID senior = seniorAtHome();
        String token = JsonPath.read(perform(user, post("/api/v1/seniors/" + senior + "/sos-button")).andReturn().getResponse().getContentAsString(), "$.token");
        double market = LAT + 3 * KM;
        String out = button("start", Map.of("token", token, "need", "ANYONE", "latitude", market, "longitude", LNG, "accuracyM", 15), 200);
        assertThat((String) JsonPath.read(out, "$.current.locationSource")).isEqualTo("DEVICE");
        Helper ravi = person("Ravi Kumar", 3.2, false);
        tick(31);
        // Away from home the home address would send the helper to the wrong place, so only the map point is given.
        String accepted = act(ravi, "accept", 200);
        assertThat((Object) JsonPath.read(accepted, "$.address")).isNull();
        assertThat((Object) JsonPath.read(accepted, "$.accessNotes")).isNull();
        button("cancel", Map.of("token", token), 200);
        String vague = button("start", Map.of("token", token, "need", "ANYONE", "latitude", market, "longitude", LNG, "accuracyM", 5000), 200);
        assertThat((String) JsonPath.read(vague, "$.current.locationSource")).isEqualTo("HOME");
    }

    @Test
    void familyCanBookForAParentAndPressesJoinTheSameEmergency() throws Exception {
        UUID senior = seniorAtHome();
        String token = JsonPath.read(perform(user, post("/api/v1/seniors/" + senior + "/sos-button")).andReturn().getResponse().getContentAsString(), "$.token");
        Map<String, Object> body = startBody("AMBULANCE"); // sends the family phone's position, which must not be used
        body.put("latitude", 12.97);
        body.put("longitude", 77.59);
        body.put("seniorId", senior.toString());
        String fam = perform(user, post("/api/v1/sos"), body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat((Double) JsonPath.read(fam, "$.latitude")).isEqualTo(LAT);
        String parent = button("start", Map.of("token", token, "need", "ANYONE"), 200);
        assertThat((String) JsonPath.read(parent, "$.current.id")).isEqualTo(JsonPath.read(fam, "$.id"));
    }

    @Test
    void accessRules() throws Exception {
        UUID senior = seniorAtHome();
        String first = JsonPath.read(perform(user, post("/api/v1/seniors/" + senior + "/sos-button")).andReturn().getResponse().getContentAsString(), "$.token");
        String second = JsonPath.read(perform(user, post("/api/v1/seniors/" + senior + "/sos-button")).andReturn().getResponse().getContentAsString(), "$.token");
        button("view", Map.of("token", first), 404); // replaced
        button("view", Map.of("token", second), 200);
        perform(user, delete("/api/v1/seniors/" + senior + "/sos-button")).andExpect(status().isNoContent());
        button("start", Map.of("token", second, "need", "ANYONE"), 404);

        Helper ravi = person("Ravi Kumar", 0.8, false);
        String sos = start("ANYONE");
        Session stranger = registerFamily("Stranger", "stranger@example.com");
        perform(stranger, get("/api/v1/sos/" + id(sos))).andExpect(status().isNotFound());
        perform(stranger, post("/api/v1/sos/" + id(sos) + "/cancel")).andExpect(status().isNotFound());
        perform(stranger, post("/api/v1/seniors/" + senior + "/sos-button")).andExpect(status().isNotFound());
        Map<String, Object> body = startBody("ANYONE");
        body.put("seniorId", senior.toString());
        perform(stranger, post("/api/v1/sos"), body).andExpect(status().isNotFound());
        perform(stranger, get("/api/v1/ops/sos")).andExpect(status().isForbidden());
        perform(stranger, get("/api/v1/responder/sos")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/sos/" + id(sos))).andExpect(status().isUnauthorized());
        Helper other = person("Sunita Devi", 0.9, false);
        perform(other.s, post(path(ravi, "accept"))).andExpect(status().isNotFound());

        perform(admin, post("/api/v1/ops/sos/" + id(sos) + "/close"), Map.of("note", "Spoke to her, she is fine")).andExpect(status().isOk());
        act(ravi, "accept", 409);
    }

    @Test
    void hospitalSignUpNeedsAName() throws Exception {
        Map<String, Object> reg = new HashMap<>(Map.of("fullName", "Desk Person", "email", "desk@example.com", "phone", nextPhone(),
                "password", PASSWORD, "city", "Jaipur", "kind", "HOSPITAL"));
        mvc.perform(post("/api/v1/auth/register-responder").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(reg)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from users where email = 'desk@example.com'", Integer.class)).isZero();
    }

    // ---------- helpers ----------

    record Helper(UUID id, Session s) {}

    interface Call { int run(int i) throws Exception; }

    List<Integer> together(int n, Call call) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int k = i;
                results.add(pool.submit(() -> { go.await(); return call.run(k); }));
            }
            go.countDown();
            List<Integer> out = new ArrayList<>();
            for (Future<Integer> f : results) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    Helper person(String name, double km, boolean vehicle) throws Exception {
        Helper h = signUp(name, null, km, vehicle);
        onDuty(h);
        return h;
    }

    Helper hospital(String name, double km) throws Exception {
        Helper h = signUp("Desk " + name, name, km, true);
        onDuty(h);
        // A hospital shares its place once; it must not go stale like a person's.
        jdbc.update("update responders set location_updated_at = location_updated_at - interval '30 days' where id = ?", h.id);
        return h;
    }

    void onDuty(Helper h) throws Exception {
        perform(admin, post("/api/v1/admin/responders/" + h.id + "/verification"), Map.of("status", "VERIFIED", "note", "Papers seen")).andExpect(status().isOk());
        perform(h.s, put("/api/v1/responder/me/availability"), Map.of("available", true)).andExpect(status().isOk());
    }

    Helper signUp(String name, String organisation, double km, boolean vehicle) throws Exception {
        String mail = name.toLowerCase().replace(' ', '.') + "@example.com";
        Map<String, Object> reg = new HashMap<>(Map.of("fullName", name, "email", mail, "phone", nextPhone(), "password", PASSWORD,
                "city", "Jaipur", "hasVehicle", vehicle));
        if (organisation != null) {
            reg.put("kind", "HOSPITAL");
            reg.put("organisationName", organisation);
        }
        String body = mvc.perform(post("/api/v1/auth/register-responder").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(reg))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Session s = new Session(UUID.fromString(JsonPath.read(body, "$.user.id")), JsonPath.read(body, "$.accessToken"),
                JsonPath.read(body, "$.refreshToken"), mail);
        String me = perform(s, get("/api/v1/responder/me")).andReturn().getResponse().getContentAsString();
        Helper h = new Helper(UUID.fromString(JsonPath.read(me, "$.id")), s);
        moveTo(h, km);
        return h;
    }

    void moveTo(Helper h, double km) throws Exception {
        perform(h.s, put("/api/v1/responder/me/location"), Map.of("latitude", LAT + km * KM, "longitude", LNG, "accuracyM", 20)).andExpect(status().isOk());
    }

    Map<String, Object> startBody(String need) {
        return new HashMap<>(Map.of("need", need, "latitude", LAT, "longitude", LNG, "accuracyM", 12, "contactPhone", "+919812345678"));
    }

    String start(String need) throws Exception {
        return perform(user, post("/api/v1/sos"), startBody(need)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    void cancel(String sos) throws Exception {
        perform(user, post("/api/v1/sos/" + id(sos) + "/cancel")).andExpect(status().isOk());
    }

    String id(String sos) { return JsonPath.read(sos, "$.id"); }

    String view(String sos) throws Exception {
        return perform(user, get("/api/v1/sos/" + id(sos))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    String jobs(Helper h) throws Exception {
        return perform(h.s, get("/api/v1/responder/sos")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    String path(Helper h, String action) throws Exception {
        return "/api/v1/responder/sos/" + JsonPath.read(jobs(h), "$[0].id") + "/" + action;
    }

    String act(Helper h, String action, int expected) throws Exception {
        return perform(h.s, post(path(h, action))).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    /** The parent's phone: no session, only the link's token. */
    String button(String action, Map<String, Object> body, int expected) throws Exception {
        MockHttpServletRequestBuilder req = post("/api/v1/sos-button/" + action).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    UUID seniorAtHome() throws Exception {
        UUID senior = createSenior(user);
        jdbc.update("update elderly_profiles set latitude = ?, longitude = ? where id = ?", LAT, LNG, senior);
        return senior;
    }

    void tick(int seconds) {
        clock.advance(Duration.ofSeconds(seconds));
        runner.runOnce();
    }
}
