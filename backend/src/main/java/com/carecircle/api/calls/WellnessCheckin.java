package com.carecircle.api.calls;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "wellness_checkins")
public class WellnessCheckin {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    private UUID callScheduleId;
    private String slot;
    private Instant scheduledFor;
    @Enumerated(EnumType.STRING)
    private CheckinState state = CheckinState.SCHEDULED;
    private Instant stateChangedAt = Instant.now();
    private int attemptsMade;
    private String outcomeNote;
    private boolean needsAttention;
    private Instant attentionResolvedAt;
    private UUID attentionResolvedBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long version;

    protected WellnessCheckin() {}

    public WellnessCheckin(UUID seniorId, UUID scheduleId, String slot, Instant scheduledFor) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.callScheduleId = scheduleId;
        this.slot = slot;
        this.scheduledFor = scheduledFor;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public void moveTo(CheckinState s, Instant now, String note) {
        this.state = s;
        this.stateChangedAt = now;
        if (note != null) this.outcomeNote = note;
        if (s == CheckinState.UNREACHABLE || s == CheckinState.EMERGENCY_FLAGGED || s == CheckinState.COMPLETED_WITH_CONCERN) {
            this.needsAttention = true;
        }
    }

    public void resolveAttention(UUID by, Instant now, String note) {
        this.attentionResolvedAt = now;
        this.attentionResolvedBy = by;
        if (note != null) this.outcomeNote = (outcomeNote == null ? "" : outcomeNote + " | ") + "Resolved: " + note;
    }

    public int nextAttemptNumber() { return ++attemptsMade; }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public String getSlot() { return slot; }
    public Instant getScheduledFor() { return scheduledFor; }
    public CheckinState getState() { return state; }
    public Instant getStateChangedAt() { return stateChangedAt; }
    public int getAttemptsMade() { return attemptsMade; }
    public String getOutcomeNote() { return outcomeNote; }
    public boolean isNeedsAttention() { return needsAttention; }
    public Instant getAttentionResolvedAt() { return attentionResolvedAt; }
}
