package com.carecircle.api.calls;

import com.carecircle.api.care.AccessPolicy;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.ElderlyProfileRepository;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckinQueries {
    public record AttemptView(int attemptNumber, Instant requestedAt, Instant answeredAt, Instant endedAt,
                              Integer durationSeconds, String outcome) {}
    /** Summary fields are null unless the viewer may see health-related information. */
    public record CheckinView(UUID id, UUID seniorId, String seniorName, String slot, Instant scheduledFor, String state,
                              Instant stateChangedAt, int attemptsMade, String note, boolean needsAttention,
                              Instant attentionResolvedAt, List<AttemptView> attempts, String summary, String wellbeing,
                              String medicines, boolean helpRequested, List<String> concerns, boolean distressDetected,
                              boolean summaryHidden) {}

    private final WellnessCheckinRepository checkins;
    private final CallAttemptRepository attempts;
    private final CallSessionRepository sessions;
    private final ElderlyProfileRepository seniors;
    private final AccessPolicy access;
    private final Clock clock;

    public CheckinQueries(WellnessCheckinRepository checkins, CallAttemptRepository attempts, CallSessionRepository sessions,
                          ElderlyProfileRepository seniors, AccessPolicy access, Clock clock) {
        this.checkins = checkins;
        this.attempts = attempts;
        this.sessions = sessions;
        this.seniors = seniors;
        this.access = access;
        this.clock = clock;
    }

    @Transactional
    public List<CheckinView> forSenior(User user, UUID seniorId, int days) {
        var a = access.require(user, seniorId, Capability.VIEW);
        boolean health = a.isStaff() ? user.hasPermission(StaffPermission.HEALTH_DATA)
                : a.relationship().map(r -> r.canViewHealth()).orElse(false);
        Instant since = clock.instant().minus(Duration.ofDays(Math.min(Math.max(days, 1), 30)));
        String name = a.senior().getPreferredName();
        return checkins.findForSeniorSince(seniorId, since).stream()
                .filter(c -> !c.getScheduledFor().isAfter(clock.instant().plus(Duration.ofHours(24))))
                .map(c -> view(c, name, health)).toList();
    }

    @Transactional(readOnly = true)
    public List<CheckinView> needingAttention(User staff) {
        boolean health = staff.hasPermission(StaffPermission.HEALTH_DATA);
        return checkins.findNeedingAttention().stream()
                .map(c -> view(c, seniors.findById(c.getElderlyProfileId()).map(p -> p.getFullName()).orElse("?"), health))
                .toList();
    }

    CheckinView view(WellnessCheckin c, String name, boolean health) {
        List<CallAttempt> list = attempts.findForCheckin(c.getId());
        List<AttemptView> av = list.stream().map(x -> new AttemptView(x.getAttemptNumber(), x.getRequestedAt(), x.getAnsweredAt(),
                x.getEndedAt(), x.getDurationSeconds(), x.getOutcome() == null ? null : x.getOutcome().name())).toList();
        CallSession s = list.stream().map(x -> sessions.findByAttempt(x.getId()).orElse(null))
                .filter(java.util.Objects::nonNull).reduce((x, y) -> y).orElse(null);
        boolean hasSummary = s != null;
        boolean distress = s != null && s.isDistressDetected();
        // The note can contain symptoms (e.g. phrases said on the call); hide it with the summary.
        String note = health || c.getState() == CheckinState.UNREACHABLE || c.getState().name().startsWith("SKIPPED") ? c.getOutcomeNote() : null;
        return new CheckinView(c.getId(), c.getElderlyProfileId(), name, c.getSlot(), c.getScheduledFor(), c.getState().name(),
                c.getStateChangedAt(), c.getAttemptsMade(), note, c.isNeedsAttention(), c.getAttentionResolvedAt(), av,
                health && hasSummary ? s.getSummaryText() : null,
                health && hasSummary ? s.getWellbeing() : null,
                health && hasSummary ? s.getMedicinesConfirmed() : null,
                hasSummary && s.isHelpRequested(),
                health && hasSummary ? Arrays.asList(s.getConcerns()) : List.of(),
                distress,
                hasSummary && !health);
    }
}
