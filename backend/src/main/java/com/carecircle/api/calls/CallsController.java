package com.carecircle.api.calls;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.identity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CallsController {
    private final ScheduleService schedules;
    private final CheckinQueries queries;
    private final WellnessCheckinRepository checkins;
    private final CurrentUserService current;
    private final AuditService audit;
    private final Clock clock;

    public CallsController(ScheduleService schedules, CheckinQueries queries, WellnessCheckinRepository checkins,
                           CurrentUserService current, AuditService audit, Clock clock) {
        this.schedules = schedules;
        this.queries = queries;
        this.checkins = checkins;
        this.current = current;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping("/seniors/{id}/call-schedules")
    public List<ScheduleService.ScheduleView> schedules(@PathVariable UUID id) {
        return schedules.list(current.require(), id);
    }

    @PutMapping("/seniors/{id}/call-schedules")
    public List<ScheduleService.ScheduleView> updateSchedules(@PathVariable UUID id,
                                                             @Valid @RequestBody List<ScheduleService.ScheduleUpdate> body) {
        return schedules.update(current.require(), id, body);
    }

    @GetMapping("/seniors/{id}/checkins")
    public List<CheckinQueries.CheckinView> checkins(@PathVariable UUID id, @RequestParam(defaultValue = "3") int days) {
        return queries.forSenior(current.require(), id, days);
    }

    @GetMapping("/ops/attention")
    public List<CheckinQueries.CheckinView> attention() {
        User u = requireStaff();
        return queries.needingAttention(u);
    }

    public record ResolveRequest(@NotBlank @Size(max = 1000) String note) {}

    /** A human records what they did (e.g. "Called son, father is fine, phone was on silent"). */
    @PostMapping("/ops/attention/{checkinId}/resolve")
    @Transactional
    public Map<String, String> resolve(@PathVariable UUID checkinId, @Valid @RequestBody ResolveRequest req) {
        User u = requireStaff();
        WellnessCheckin c = checkins.findForUpdate(checkinId).orElseThrow(() -> ApiException.notFound("Check-in"));
        if (!c.isNeedsAttention() || c.getAttentionResolvedAt() != null) {
            throw ApiException.conflict("NOT_OPEN", "This item is not waiting for attention");
        }
        c.resolveAttention(u.getId(), clock.instant(), req.note().trim());
        checkins.saveAndFlush(c);
        audit.record(Entry.of(u.getId(), "ATTENTION_RESOLVED", "wellness_checkin", c.getId(), c.getElderlyProfileId()));
        return Map.of("status", "RESOLVED");
    }

    private User requireStaff() {
        User u = current.require();
        if (!u.getRole().isStaff()) throw ApiException.forbidden("Staff only");
        return u;
    }
}
