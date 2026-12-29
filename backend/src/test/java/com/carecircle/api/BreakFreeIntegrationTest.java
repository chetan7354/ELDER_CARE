package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Habits, small tasks, focus sessions and screen-time notes: private, self-reported, and forgiving. */
class BreakFreeIntegrationTest extends IntegrationTestBase {
    static final String BASE = "/api/v1/me/breakfree";
    static final List<String> TABLES = List.of("breakfree_consents", "habits", "habit_days", "small_tasks", "focus_sessions", "screen_goals", "screen_days");
    Session priya;

    @BeforeEach
    void setUp() throws Exception {
        priya = registerFamily("Priya", "priya@example.com");
    }

    @Test
    void nothingIsSavedBeforeAnAdultAgrees() throws Exception {
        perform(priya, get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.consented").value(false));
        perform(priya, post(BASE + "/habits"), Map.of("name", "Walk")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONSENT_NEEDED"));
        perform(priya, post(BASE + "/tasks"), Map.of("title", "Call Maa")).andExpect(status().isConflict());
        perform(priya, post(BASE + "/focus"), Map.of("id", UUID.randomUUID(), "minutes", 25)).andExpect(status().isConflict());
        perform(priya, put(BASE + "/screen-goal"), Map.of("socialMinutes", 60)).andExpect(status().isConflict());
        perform(priya, put(BASE + "/screen-days/" + today()), Map.of("socialMinutes", 60)).andExpect(status().isConflict());
        perform(priya, post(BASE + "/consent"), Map.of("noticeVersion", "2026-12", "adult", false)).andExpect(status().isBadRequest());
        agree(priya);
        agree(priya);
        assertThat(auditCount("BREAKFREE_CONSENT_GRANTED")).isEqualTo(1);
    }

    @Test
    void habitsAreTickedForRecentDaysOnly() throws Exception {
        agree(priya);
        String id = habit(priya, "  Evening walk ");
        tick(id, today()).andExpect(status().isNoContent());
        tick(id, today()).andExpect(status().isNoContent()); // twice is once
        tick(id, today().minusDays(6)).andExpect(status().isNoContent());
        tick(id, today().minusDays(7)).andExpect(status().isBadRequest());
        tick(id, today().plusDays(1)).andExpect(status().isBadRequest());
        String v = view(priya);
        assertThat((String) JsonPath.read(v, "$.habits[0].name")).isEqualTo("Evening walk");
        assertThat((List<String>) JsonPath.read(v, "$.habits[0].doneDays")).containsExactly(today().minusDays(6).toString(), today().toString());
        perform(priya, delete(BASE + "/habits/" + id + "/days/" + today())).andExpect(status().isNoContent());
        assertThat((Integer) JsonPath.read(view(priya), "$.weeks[0].habitTicks")).isEqualTo(1);
    }

    @Test
    void unfinishedTasksWaitAWeekAndFinishedOnesLeaveTheNextDay() throws Exception {
        agree(priya);
        String done = task(priya, "Pay the bill");
        clock.advance(Duration.ofMinutes(1)); // the list is in the order things were added
        task(priya, "Sort one drawer");
        perform(priya, put(BASE + "/tasks/" + done), Map.of("done", true)).andExpect(status().isNoContent());
        assertThat(titles()).containsExactly("Pay the bill", "Sort one drawer");
        clock.advance(Duration.ofDays(1));
        assertThat(titles()).containsExactly("Sort one drawer");
        assertThat((Integer) JsonPath.read(view(priya), "$.weeks[0].tasksDone")).isEqualTo(1);
        clock.advance(Duration.ofDays(6));
        assertThat(titles()).isEmpty();
    }

    @Test
    void aFinishedFocusSessionCountsOnceAndWeeksAreKeptApart() throws Exception {
        agree(priya);
        Map<String, Object> session = Map.of("id", UUID.randomUUID(), "minutes", 25);
        perform(priya, post(BASE + "/focus"), session).andExpect(status().isNoContent());
        perform(priya, post(BASE + "/focus"), session).andExpect(status().isNoContent());
        perform(priya, put(BASE + "/screen-days/" + today()), Map.of("socialMinutes", 120, "reelsMinutes", 60)).andExpect(status().isNoContent());
        assertThat((Integer) JsonPath.read(view(priya), "$.focusMinutesToday")).isEqualTo(25);
        clock.advance(Duration.ofDays(7));
        perform(priya, put(BASE + "/screen-days/" + today()), Map.of("socialMinutes", 90)).andExpect(status().isNoContent());
        perform(priya, put(BASE + "/screen-days/" + today().minusDays(1)), Map.of("socialMinutes", 31)).andExpect(status().isNoContent());
        String v = view(priya);
        assertThat((Integer) JsonPath.read(v, "$.weeks.length()")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(v, "$.weeks[0].focusMinutes")).isZero();
        assertThat((Integer) JsonPath.read(v, "$.weeks[0].averageSocialMinutes")).isEqualTo(61); // 60.5, over filled-in days only
        assertThat((Object) JsonPath.read(v, "$.weeks[0].averageReelsMinutes")).isNull();
        assertThat((Integer) JsonPath.read(v, "$.weeks[1].focusMinutes")).isEqualTo(25);
        assertThat((Integer) JsonPath.read(v, "$.weeks[1].averageReelsMinutes")).isEqualTo(60);
        assertThat((Object) JsonPath.read(v, "$.weeks[2].averageSocialMinutes")).isNull();
    }

    @Test
    void aScreenGoalCanBeChangedAndRemoved() throws Exception {
        agree(priya);
        perform(priya, put(BASE + "/screen-goal"), Map.of("socialMinutes", 90, "reelsMinutes", 30)).andExpect(status().isNoContent());
        perform(priya, put(BASE + "/screen-goal"), Map.of("socialMinutes", 60)).andExpect(status().isNoContent());
        perform(priya, get(BASE)).andExpect(jsonPath("$.screenGoal.socialMinutes").value(60)).andExpect(jsonPath("$.screenGoal.reelsMinutes").isEmpty());
        perform(priya, delete(BASE + "/screen-goal")).andExpect(status().isNoContent());
        perform(priya, get(BASE)).andExpect(jsonPath("$.screenGoal").isEmpty());
    }

    @Test
    void nobodyElseCanSeeOrChangeAnything() throws Exception {
        agree(priya);
        String habit = habit(priya, "Quit smoking");
        String task = task(priya, "Private task");
        Session other = registerFamily("Neha", "neha@example.com");
        agree(other);
        String v = view(other);
        assertThat((List<?>) JsonPath.read(v, "$.habits")).isEmpty();
        assertThat((List<?>) JsonPath.read(v, "$.tasks")).isEmpty();
        perform(other, put(BASE + "/habits/" + habit + "/days/" + today())).andExpect(status().isNotFound());
        perform(other, delete(BASE + "/habits/" + habit)).andExpect(status().isNotFound());
        perform(other, put(BASE + "/tasks/" + task), Map.of("done", true)).andExpect(status().isNotFound());
        perform(other, delete(BASE + "/tasks/" + task)).andExpect(status().isNotFound());
        for (Session staff : List.of(staff(Role.ADMIN, StaffPermission.HEALTH_DATA), staff(Role.OPS_AGENT, StaffPermission.HEALTH_DATA))) {
            perform(staff, get(BASE)).andExpect(status().isForbidden());
        }
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where details::text ilike '%smoking%'", Long.class)).isZero();
    }

    @Test
    void withdrawingAndDeletingTheAccountEraseEverything() throws Exception {
        fillEverything();
        perform(priya, delete(BASE)).andExpect(status().isNoContent());
        for (String t : TABLES) assertThat(rows(t)).as(t).isZero();
        assertThat(auditCount("BREAKFREE_CONSENT_WITHDRAWN")).isEqualTo(1);

        fillEverything();
        perform(staff(Role.ADMIN), post("/api/v1/admin/accounts/" + priya.userId() + "/deletion"),
                Map.of("reason", "They asked us to", "parentsErased", List.of())).andExpect(status().is2xxSuccessful());
        for (String t : TABLES) assertThat(rows(t)).as(t).isZero();
    }

    @Test
    void badInputAndTooMuchAreRejected() throws Exception {
        agree(priya);
        perform(priya, post(BASE + "/habits"), Map.of("name", "  ")).andExpect(status().isBadRequest());
        perform(priya, post(BASE + "/habits"), Map.of("name", "x".repeat(61))).andExpect(status().isBadRequest());
        perform(priya, post(BASE + "/tasks"), Map.of("title", "x".repeat(121))).andExpect(status().isBadRequest());
        perform(priya, post(BASE + "/focus"), Map.of("id", UUID.randomUUID(), "minutes", 600)).andExpect(status().isBadRequest());
        perform(priya, put(BASE + "/screen-goal"), Map.of("socialMinutes", 30, "reelsMinutes", 40)).andExpect(status().isBadRequest());
        perform(priya, put(BASE + "/screen-days/" + today()), Map.of("socialMinutes", 1441)).andExpect(status().isBadRequest());
        for (int i = 0; i < 10; i++) { habit(priya, "Habit " + i); task(priya, "Task " + i); }
        perform(priya, post(BASE + "/habits"), Map.of("name", "One more")).andExpect(status().isConflict());
        perform(priya, post(BASE + "/tasks"), Map.of("title", "One more")).andExpect(status().isConflict());
    }

    private void fillEverything() throws Exception {
        agree(priya);
        tick(habit(priya, "Read"), today());
        task(priya, "Call Maa");
        perform(priya, post(BASE + "/focus"), Map.of("id", UUID.randomUUID(), "minutes", 25));
        perform(priya, put(BASE + "/screen-goal"), Map.of("socialMinutes", 60));
        perform(priya, put(BASE + "/screen-days/" + today()), Map.of("socialMinutes", 60));
        for (String t : TABLES) assertThat(rows(t)).as(t).isEqualTo(1);
    }

    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata"))); }

    private void agree(Session s) throws Exception {
        perform(s, post(BASE + "/consent"), Map.of("noticeVersion", "2026-12", "adult", true)).andExpect(status().isNoContent());
    }

    private String habit(Session s, String name) throws Exception {
        return JsonPath.read(perform(s, post(BASE + "/habits"), Map.of("name", name)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String task(Session s, String title) throws Exception {
        return JsonPath.read(perform(s, post(BASE + "/tasks"), Map.of("title", title)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private org.springframework.test.web.servlet.ResultActions tick(String habit, LocalDate day) throws Exception {
        return perform(priya, put(BASE + "/habits/" + habit + "/days/" + day));
    }

    private String view(Session s) throws Exception {
        return perform(s, get(BASE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private List<String> titles() throws Exception { return JsonPath.read(view(priya), "$.tasks[*].title"); }

    private long rows(String table) { return jdbc.queryForObject("select count(*) from " + table, Long.class); }
}
