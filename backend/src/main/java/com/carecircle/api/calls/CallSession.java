package com.carecircle.api.calls;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A connected conversation. Transcript is kept only with CALL_RECORDING consent, and expires. */
@Entity
@Table(name = "call_sessions")
public class CallSession {
    @Id
    private UUID id;
    private UUID callAttemptId;
    private String mode;
    private String dialogueEngine;
    private String language;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String state = "{}";
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String transcript;
    private Instant transcriptExpiresAt;
    private boolean distressDetected;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private String[] distressPhrases = new String[0];
    private String summaryText;
    private String wellbeing;
    private boolean helpRequested;
    private String medicinesConfirmed;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private String[] concerns = new String[0];
    private Instant endedAt;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected CallSession() {}

    public CallSession(UUID attemptId, String mode, String engine, String language) {
        this.id = UUID.randomUUID();
        this.callAttemptId = attemptId;
        this.mode = mode;
        this.dialogueEngine = engine;
        this.language = language;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getCallAttemptId() { return callAttemptId; }
    public String getMode() { return mode; }
    public String getDialogueEngine() { return dialogueEngine; }
    public String getLanguage() { return language; }
    public String getState() { return state; }
    public void setState(String s) { state = s; }
    public String getTranscript() { return transcript; }
    public void setTranscript(String t, Instant expires) { transcript = t; transcriptExpiresAt = expires; }
    public boolean isDistressDetected() { return distressDetected; }
    public String[] getDistressPhrases() { return distressPhrases; }
    public void flagDistress(String[] phrases) { distressDetected = true; distressPhrases = phrases; }
    public String getSummaryText() { return summaryText; }
    public String getWellbeing() { return wellbeing; }
    public boolean isHelpRequested() { return helpRequested; }
    public String getMedicinesConfirmed() { return medicinesConfirmed; }
    public String[] getConcerns() { return concerns; }
    public Instant getEndedAt() { return endedAt; }
    public void finish(String summary, String wellbeing, boolean help, String meds, String[] concerns, Instant now) {
        this.summaryText = summary;
        this.wellbeing = wellbeing;
        this.helpRequested = help;
        this.medicinesConfirmed = meds;
        this.concerns = concerns;
        this.endedAt = now;
    }
}
