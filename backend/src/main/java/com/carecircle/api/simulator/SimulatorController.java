package com.carecircle.api.simulator;

import com.carecircle.api.calls.CallEngine;
import com.carecircle.api.calls.CallEngine.ProviderEvent;
import com.carecircle.api.calls.ScheduleService;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.identity.User;
import com.carecircle.api.jobs.JobRunner;
import com.carecircle.api.telephony.SimulatorTelephonyProvider;
import com.carecircle.api.telephony.TelephonyProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

/**
 * MOCK telephony controls for free local testing. Staff only, and only when the simulator is the
 * active telephony provider (it is refused in production). Every call here is clearly a simulation.
 */
@RestController
@RequestMapping("/api/v1/simulator")
public class SimulatorController {
    private final TelephonyProvider telephony;
    private final CallEngine engine;
    private final ScheduleService schedules;
    private final JobRunner runner;
    private final CurrentUserService current;
    private final JdbcClient jdbc;

    public SimulatorController(TelephonyProvider telephony, CallEngine engine, ScheduleService schedules, JobRunner runner,
                               CurrentUserService current, JdbcClient jdbc) {
        this.telephony = telephony;
        this.engine = engine;
        this.schedules = schedules;
        this.runner = runner;
        this.current = current;
        this.jdbc = jdbc;
    }

    public record SimCall(String callId, UUID checkinId, UUID seniorId, String seniorName, String phone, String language,
                          String slot, int attemptNumber, Instant requestedAt, Instant answeredAt, boolean conversationStarted) {}

    @GetMapping("/status")
    public Map<String, Object> status() {
        sim();
        return Map.of("mode", "SIMULATOR", "telephonyOutage", ((SimulatorTelephonyProvider) telephony).isOutage(),
                "note", "No real calls are made. You play the parent.");
    }

    @GetMapping("/calls")
    public List<SimCall> calls() {
        sim();
        return jdbc.sql("""
                select a.provider_call_id, c.id as checkin_id, p.id as senior_id, p.full_name, p.phone_e164, p.preferred_language,
                       c.slot, a.attempt_number, a.requested_at, a.answered_at,
                       exists(select 1 from call_sessions s where s.call_attempt_id = a.id) as started
                from call_attempts a join wellness_checkins c on c.id = a.checkin_id join elderly_profiles p on p.id = c.elderly_profile_id
                where a.provider = 'simulator' and a.requested_at is not null and a.ended_at is null
                order by a.requested_at
                """)
                .query((rs, i) -> new SimCall(rs.getString(1), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8),
                        rs.getTimestamp(9).toInstant(), rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant(),
                        rs.getBoolean(11)))
                .list();
    }

    public record EventRequest(@NotNull ProviderEvent event, @Size(max = 100) String eventId) {}

    /** Sends a provider status event exactly as a real webhook would. Re-sending the same eventId is a no-op. */
    @PostMapping("/calls/{callId}/events")
    public Map<String, Object> event(@PathVariable String callId, @Valid @RequestBody EventRequest req) {
        sim();
        String id = req.eventId() == null ? UUID.randomUUID().toString() : req.eventId();
        boolean applied = engine.recordProviderEvent(SimulatorTelephonyProvider.NAME, id, callId, req.event(),
                "{\"source\":\"simulator\",\"event\":\"" + req.event() + "\"}");
        return Map.of("eventId", id, "applied", applied, "duplicate", !applied);
    }

    @PostMapping("/calls/{callId}/conversation")
    public CallEngine.ConversationTurn startConversation(@PathVariable String callId) {
        sim();
        return engine.openConversation(SimulatorTelephonyProvider.NAME, callId);
    }

    public record SayRequest(@NotNull @Size(max = 1000) String text) {}

    @PostMapping("/calls/{callId}/say")
    public CallEngine.ConversationTurn say(@PathVariable String callId, @Valid @RequestBody SayRequest req) {
        sim();
        return engine.seniorSays(SimulatorTelephonyProvider.NAME, callId, req.text());
    }

    public record AdHocRequest(@NotNull UUID seniorId, @NotNull @Pattern(regexp = "MORNING|AFTERNOON|EVENING") String slot) {}

    /** Starts a check-in now instead of waiting for 9 AM. */
    @PostMapping("/checkins")
    public Map<String, Object> adHoc(@Valid @RequestBody AdHocRequest req) {
        User u = sim();
        UUID id = schedules.createAdHocCheckin(u, req.seniorId(), req.slot());
        runner.runOnce();
        runner.runOnce();
        return Map.of("checkinId", id);
    }

    /** Test-mode time skip: runs this check-in's waiting retry/timeout jobs now. */
    @PostMapping("/checkins/{checkinId}/fast-forward")
    public Map<String, Object> fastForward(@PathVariable UUID checkinId) {
        sim();
        int n = jdbc.sql("""
                update jobs set run_at = now() - interval '1 second', updated_at = now()
                where status = 'READY' and (payload->>'checkinId' = :c
                   or payload->>'attemptId' in (select id::text from call_attempts where checkin_id = :cid))
                """).param("c", checkinId.toString()).param("cid", checkinId).update();
        int ran = 0;
        for (int i = 0; i < 3; i++) ran += runner.runOnce();
        return Map.of("jobsMovedForward", n, "jobsRun", ran);
    }

    public record OutageRequest(@NotNull Boolean down) {}

    @PutMapping("/outage")
    public Map<String, Object> outage(@Valid @RequestBody OutageRequest req) {
        sim();
        ((SimulatorTelephonyProvider) telephony).setOutage(req.down());
        return Map.of("telephonyOutage", req.down());
    }

    private User sim() {
        User u = current.require();
        if (!u.getRole().isStaff()) throw ApiException.forbidden("Staff only");
        if (!(telephony instanceof SimulatorTelephonyProvider)) {
            throw ApiException.notFound("Simulator");
        }
        return u;
    }
}
