package com.carecircle.api.breakfree;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.breakfree.BreakFreeDtos.*;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.common.RateLimiter;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A person's own habits, small tasks, focus sessions and screen-time notes. Every query is limited to the
 * signed-in user, as for mood check-ins. There are no streaks to lose: a missed day only leaves a gap, and
 * a task that wasn't finished stays on the list for a week.
 */
@Service
public class BreakFreeService {
    public static final String NOTICE_VERSION = "2026-12";
    static final int MAX_HABITS = 10;
    static final int MAX_OPEN_TASKS = 10;
    private static final int WEEKS = 4;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JdbcClient jdbc;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public BreakFreeService(JdbcClient jdbc, AuditService audit, RateLimiter rateLimiter, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BreakFreeView view(User user) {
        requireFamily(user);
        LocalDate today = today();
        Optional<Instant> consent = jdbc.sql("select granted_at from breakfree_consents where user_id = :u").param("u", user.getId())
                .query((rs, i) -> rs.getTimestamp(1).toInstant()).optional();
        if (consent.isEmpty()) return new BreakFreeView(false, null, today, List.of(), List.of(), List.of(), 0, null, List.of(), List.of());

        UUID u = user.getId();
        LocalDate first = today.minusDays(6);
        List<HabitView> habits = jdbc.sql("""
                select h.id, h.name, array(select d.day from habit_days d where d.habit_id = h.id and d.day between :first and :today order by d.day)
                from habits h where h.user_id = :u order by h.created_at, h.id
                """).param("u", u).param("first", first).param("today", today)
                .query((rs, i) -> new HabitView(rs.getObject(1, UUID.class), rs.getString(2),
                        List.of((java.sql.Date[]) rs.getArray(3).getArray()).stream().map(java.sql.Date::toLocalDate).toList())).list();
        List<TaskView> tasks = jdbc.sql("""
                select id, title, done_day is not null from small_tasks
                where user_id = :u and (done_day = :today or (done_day is null and day >= :first)) order by created_at, id
                """).param("u", u).param("first", first).param("today", today)
                .query((rs, i) -> new TaskView(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3))).list();
        int focusToday = jdbc.sql("select coalesce(sum(minutes), 0) from focus_sessions where user_id = :u and day = :today")
                .param("u", u).param("today", today).query(Integer.class).single();
        ScreenMinutes goal = jdbc.sql("select social_minutes, reels_minutes from screen_goals where user_id = :u").param("u", u)
                .query((rs, i) -> new ScreenMinutes(rs.getInt(1), rs.getObject(2, Integer.class))).optional().orElse(null);
        List<ScreenDay> screen = jdbc.sql("""
                select day, social_minutes, reels_minutes from screen_days where user_id = :u and day between :first and :today order by day
                """).param("u", u).param("first", first).param("today", today)
                .query((rs, i) -> new ScreenDay(rs.getObject(1, LocalDate.class), rs.getInt(2), rs.getObject(3, Integer.class))).list();
        return new BreakFreeView(true, consent.get(), today, IntStream.range(0, 7).mapToObj(first::plusDays).toList(),
                habits, tasks, focusToday, goal, screen, weeks(u, today));
    }

    private List<Week> weeks(UUID user, LocalDate today) {
        return jdbc.sql("""
                select w.first, w.last,
                  (select count(*) from habit_days d join habits h on h.id = d.habit_id where h.user_id = :u and d.day between w.first and w.last),
                  (select count(*) from small_tasks t where t.user_id = :u and t.done_day between w.first and w.last),
                  (select coalesce(sum(f.minutes), 0) from focus_sessions f where f.user_id = :u and f.day between w.first and w.last),
                  s.days, s.social, s.reels
                from (select :today::date - 7 * n - 6 as first, :today::date - 7 * n as last from generate_series(0, :weeks - 1) n) w
                cross join lateral (select count(*) as days, round(avg(social_minutes))::int as social, round(avg(reels_minutes))::int as reels
                                    from screen_days where user_id = :u and day between w.first and w.last) s
                order by w.last desc
                """).param("u", user).param("today", today).param("weeks", WEEKS)
                .query((rs, i) -> new Week(rs.getObject(1, LocalDate.class), rs.getObject(2, LocalDate.class), rs.getInt(3), rs.getInt(4),
                        rs.getInt(5), rs.getInt(6), rs.getObject(7, Integer.class), rs.getObject(8, Integer.class))).list();
    }

    @Transactional
    public void agree(User user, ConsentRequest req) {
        requireFamily(user);
        int added = jdbc.sql("""
                insert into breakfree_consents (user_id, notice_version, adult_confirmed, granted_at) values (:u, :v, true, :now)
                on conflict (user_id) do nothing
                """).param("u", user.getId()).param("v", req.noticeVersion()).param("now", now()).update();
        if (added == 1) {
            audit.record(Entry.of(user.getId(), "BREAKFREE_CONSENT_GRANTED", "user", user.getId(), null)
                    .withDetails(Map.of("noticeVersion", req.noticeVersion())));
        }
    }

    @Transactional
    public void withdrawAndErase(User user) {
        requireFamily(user);
        int removed = jdbc.sql("delete from breakfree_consents where user_id = :u").param("u", user.getId()).update();
        if (removed == 1) audit.record(Entry.of(user.getId(), "BREAKFREE_CONSENT_WITHDRAWN", "user", user.getId(), null));
    }

    @Transactional
    public HabitView addHabit(User user, HabitRequest req) {
        beginWrite(user);
        int have = jdbc.sql("select count(*) from habits where user_id = :u").param("u", user.getId()).query(Integer.class).single();
        if (have >= MAX_HABITS) throw ApiException.conflict("TOO_MANY_HABITS", "Ten habits is plenty at once. Remove one to add another.");
        HabitView h = new HabitView(UUID.randomUUID(), req.name().trim(), List.of());
        jdbc.sql("insert into habits (id, user_id, name, created_at) values (:id, :u, :n, :now)")
                .param("id", h.id()).param("u", user.getId()).param("n", h.name()).param("now", now()).update();
        return h;
    }

    @Transactional
    public void deleteHabit(User user, UUID id) {
        requireFamily(user);
        found(jdbc.sql("delete from habits where id = :id and user_id = :u").param("id", id).param("u", user.getId()).update(), "Habit");
    }

    @Transactional
    public void setHabitDay(User user, UUID id, LocalDate day, boolean done) {
        beginWrite(user);
        requireRecent(day);
        found(jdbc.sql("select count(*) from habits where id = :id and user_id = :u").param("id", id).param("u", user.getId())
                .query(Integer.class).single(), "Habit");
        jdbc.sql(done ? "insert into habit_days (habit_id, day) values (:id, :d) on conflict do nothing"
                : "delete from habit_days where habit_id = :id and day = :d").param("id", id).param("d", day).update();
    }

    @Transactional
    public TaskView addTask(User user, TaskRequest req) {
        beginWrite(user);
        int open = jdbc.sql("select count(*) from small_tasks where user_id = :u and done_day is null and day >= :first")
                .param("u", user.getId()).param("first", today().minusDays(6)).query(Integer.class).single();
        if (open >= MAX_OPEN_TASKS) throw ApiException.conflict("TOO_MANY_TASKS", "That's a full list. Finish or remove one before adding more.");
        TaskView t = new TaskView(UUID.randomUUID(), req.title().trim(), false);
        jdbc.sql("insert into small_tasks (id, user_id, day, title, created_at) values (:id, :u, :d, :t, :now)")
                .param("id", t.id()).param("u", user.getId()).param("d", today()).param("t", t.title()).param("now", now()).update();
        return t;
    }

    @Transactional
    public void setTaskDone(User user, UUID id, boolean done) {
        beginWrite(user);
        found(jdbc.sql("update small_tasks set done_day = case when :done then coalesce(done_day, :today) end where id = :id and user_id = :u")
                .param("done", done).param("today", today()).param("id", id).param("u", user.getId()).update(), "Task");
    }

    @Transactional
    public void deleteTask(User user, UUID id) {
        requireFamily(user);
        found(jdbc.sql("delete from small_tasks where id = :id and user_id = :u").param("id", id).param("u", user.getId()).update(), "Task");
    }

    @Transactional
    public void addFocus(User user, FocusRequest req) {
        beginWrite(user);
        jdbc.sql("insert into focus_sessions (id, user_id, day, minutes, created_at) values (:id, :u, :d, :m, :now) on conflict (id) do nothing")
                .param("id", req.id()).param("u", user.getId()).param("d", today()).param("m", req.minutes()).param("now", now()).update();
    }

    @Transactional
    public void setScreenGoal(User user, ScreenMinutes req) {
        beginWrite(user);
        requireReelsWithinSocial(req);
        jdbc.sql("""
                insert into screen_goals (user_id, social_minutes, reels_minutes) values (:u, :s, :r)
                on conflict (user_id) do update set social_minutes = excluded.social_minutes, reels_minutes = excluded.reels_minutes
                """).param("u", user.getId()).param("s", req.socialMinutes()).param("r", req.reelsMinutes(), java.sql.Types.INTEGER).update();
    }

    @Transactional
    public void removeScreenGoal(User user) {
        requireFamily(user);
        jdbc.sql("delete from screen_goals where user_id = :u").param("u", user.getId()).update();
    }

    @Transactional
    public void setScreenDay(User user, LocalDate day, ScreenMinutes req) {
        beginWrite(user);
        requireRecent(day);
        requireReelsWithinSocial(req);
        jdbc.sql("""
                insert into screen_days (user_id, day, social_minutes, reels_minutes) values (:u, :d, :s, :r)
                on conflict (user_id, day) do update set social_minutes = excluded.social_minutes, reels_minutes = excluded.reels_minutes
                """).param("u", user.getId()).param("d", day).param("s", req.socialMinutes())
                .param("r", req.reelsMinutes(), java.sql.Types.INTEGER).update();
    }

    /**
     * Checks the person has agreed, and holds that row so that one person's changes happen one at a time:
     * the limits stay exact, and nothing can be saved after a withdrawal.
     */
    private void beginWrite(User user) {
        requireFamily(user);
        rateLimiter.check("breakfree:" + user.getId(), 300, 3600);
        jdbc.sql("select user_id from breakfree_consents where user_id = :u for update").param("u", user.getId()).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.conflict("CONSENT_NEEDED", "Please read and accept the privacy note first"));
    }

    private void requireRecent(LocalDate day) {
        LocalDate today = today();
        if (day.isAfter(today) || day.isBefore(today.minusDays(6))) {
            throw ApiException.badRequest("DAY_OUT_OF_RANGE", "You can fill in today and the six days before it");
        }
    }

    private static void requireReelsWithinSocial(ScreenMinutes m) {
        if (m.reelsMinutes() != null && m.reelsMinutes() > m.socialMinutes()) {
            throw ApiException.badRequest("REELS_OVER_TOTAL", "Reels are part of your social media time, so they can't be more than it");
        }
    }

    private static void found(int rows, String what) {
        if (rows == 0) throw ApiException.notFound(what);
    }

    private LocalDate today() { return LocalDate.now(clock.withZone(IST)); }

    private Timestamp now() { return Timestamp.from(clock.instant()); }

    private static void requireFamily(User user) {
        if (user.getRole() != Role.FAMILY) throw ApiException.forbidden("This is available on family accounts only");
    }
}
