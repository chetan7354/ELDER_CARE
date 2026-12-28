package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A person's own mood check-ins: consent first, private to them, erased when they ask. */
class WellnessIntegrationTest extends IntegrationTestBase {
    static final String BASE = "/api/v1/me/wellness";
    Session priya;

    @BeforeEach
    void setUp() throws Exception {
        priya = registerFamily("Priya", "priya@example.com");
    }

    @Test
    void nothingIsSavedBeforeAnAdultAgrees() throws Exception {
        perform(priya, get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.consented").value(false));
        perform(priya, post(BASE + "/moods"), Map.of("mood", "HAPPY")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_NEEDED"));
        perform(priya, post(BASE + "/consent"), Map.of("noticeVersion", "2026-12", "adult", false)).andExpect(status().isBadRequest());
        perform(priya, post(BASE + "/consent"), Map.of("noticeVersion", "old", "adult", true)).andExpect(status().isBadRequest());
        assertThat(rows()).isZero();

        agree(priya);
        agree(priya); // a second tap changes nothing
        assertThat(auditCount("WELLNESS_CONSENT_GRANTED")).isEqualTo(1);
        perform(priya, post(BASE + "/moods"), Map.of("mood", "HAPPY", "note", "  Good walk  ")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.entry.note").value("Good walk")).andExpect(jsonPath("$.support").isEmpty());
    }

    @Test
    void entriesComeBackNewestFirstWithinTheDaysAsked() throws Exception {
        agree(priya);
        mood(priya, "SAD", null);
        clock.advance(Duration.ofDays(8));
        mood(priya, "NEUTRAL", null);
        clock.advance(Duration.ofMinutes(5));
        mood(priya, "HAPPY", null);
        assertThat(moods(priya, 7)).containsExactly("HAPPY", "NEUTRAL");
        assertThat(moods(priya, 30)).containsExactly("HAPPY", "NEUTRAL", "SAD");
    }

    @Test
    void nobodyElseCanSeeOrDeleteAnEntry() throws Exception {
        agree(priya);
        String id = JsonPath.read(mood(priya, "LONELY", "private words"), "$.entry.id");
        Session other = registerFamily("Neha", "neha@example.com");
        agree(other);
        assertThat(moods(other, 30)).isEmpty();
        perform(other, delete(BASE + "/moods/" + id)).andExpect(status().isNotFound());
        for (Session staff : List.of(staff(Role.ADMIN, StaffPermission.HEALTH_DATA), staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA))) {
            perform(staff, get(BASE)).andExpect(status().isForbidden());
        }
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        assertThat(moods(priya, 7)).containsExactly("LONELY");
        perform(priya, delete(BASE + "/moods/" + id)).andExpect(status().isNoContent());
        assertThat(rows()).isZero();
    }

    @Test
    void aWorryingNoteShowsHelpButTellsNobodyAndLeavesNoMark() throws Exception {
        createSenior(priya);
        agree(priya);
        assertThat((String) JsonPath.read(mood(priya, "SAD", "jeene ka mann nahi hai"), "$.support")).isEqualTo("CRISIS");
        assertThat((String) JsonPath.read(mood(priya, "ANXIOUS", "I have chest pain"), "$.support")).isEqualTo("EMERGENCY");
        assertThat((Object) JsonPath.read(mood(priya, "LONELY", "bahut akela lagta hai"), "$.support")).isNull();
        assertThat(jdbc.queryForObject("select count(*) from incidents", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notifications", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where details::text like '%jeene%'", Long.class)).isZero();
    }

    @Test
    void withdrawingErasesEverythingAndANewStartIsEmpty() throws Exception {
        agree(priya);
        mood(priya, "STRESSED", "exam");
        perform(priya, delete(BASE)).andExpect(status().isNoContent());
        assertThat(rows()).isZero();
        assertThat(auditCount("WELLNESS_CONSENT_WITHDRAWN")).isEqualTo(1);
        agree(priya);
        assertThat(moods(priya, 30)).isEmpty();
    }

    @Test
    void deletingTheAccountErasesMoods() throws Exception {
        agree(priya);
        mood(priya, "HAPPY", "note");
        Session owner = staff(Role.ADMIN);
        perform(owner, post("/api/v1/admin/accounts/" + priya.userId() + "/deletion"), Map.of("reason", "They asked us to", "parentsErased", List.of()))
                .andExpect(status().is2xxSuccessful());
        assertThat(rows()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from wellness_consents", Long.class)).isZero();
    }

    @Test
    void badInputIsRejected() throws Exception {
        agree(priya);
        perform(priya, post(BASE + "/moods"), Map.of("mood", "ANGRY")).andExpect(status().isBadRequest());
        perform(priya, post(BASE + "/moods"), Map.of("mood", "SAD", "note", "x".repeat(501))).andExpect(status().isBadRequest());
        assertThat(rows()).isZero();
    }

    private void agree(Session s) throws Exception {
        perform(s, post(BASE + "/consent"), Map.of("noticeVersion", "2026-12", "adult", true)).andExpect(status().isNoContent());
    }

    private String mood(Session s, String mood, String note) throws Exception {
        return perform(s, post(BASE + "/moods"), note == null ? Map.of("mood", mood) : Map.of("mood", mood, "note", note))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private List<String> moods(Session s, int days) throws Exception {
        return JsonPath.read(perform(s, get(BASE + "?days=" + days)).andReturn().getResponse().getContentAsString(), "$.moods[*].mood");
    }

    private long rows() { return jdbc.queryForObject("select count(*) from mood_entries", Long.class); }
}
