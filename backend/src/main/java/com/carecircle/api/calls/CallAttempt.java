package com.carecircle.api.calls;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "call_attempts")
public class CallAttempt {
    @Id
    private UUID id;
    private UUID checkinId;
    private int attemptNumber;
    private String provider;
    private String providerCallId;
    private Instant requestedAt;
    private Instant answeredAt;
    private Instant endedAt;
    private Integer durationSeconds;
    @Enumerated(EnumType.STRING)
    private CallOutcome outcome;
    private String rawStatus;
    private Instant expectedBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected CallAttempt() {}

    public CallAttempt(UUID checkinId, int attemptNumber, String provider) {
        this.id = UUID.randomUUID();
        this.checkinId = checkinId;
        this.attemptNumber = attemptNumber;
        this.provider = provider;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public void requested(String providerCallId, Instant now, Instant expectedBy) {
        this.providerCallId = providerCallId;
        this.requestedAt = now;
        this.expectedBy = expectedBy;
    }

    public void answered(Instant now) { this.answeredAt = now; }

    public void finish(CallOutcome outcome, String raw, Instant now) {
        this.outcome = outcome;
        this.rawStatus = raw;
        this.endedAt = now;
        if (answeredAt != null) this.durationSeconds = (int) Math.max(0, now.getEpochSecond() - answeredAt.getEpochSecond());
    }

    public boolean isFinished() { return outcome != null; }

    public UUID getId() { return id; }
    public UUID getCheckinId() { return checkinId; }
    public int getAttemptNumber() { return attemptNumber; }
    public String getProvider() { return provider; }
    public String getProviderCallId() { return providerCallId; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getAnsweredAt() { return answeredAt; }
    public Instant getEndedAt() { return endedAt; }
    public Integer getDurationSeconds() { return durationSeconds; }
    public CallOutcome getOutcome() { return outcome; }
    public String getRawStatus() { return rawStatus; }
    public Instant getExpectedBy() { return expectedBy; }
}
