package com.carecircle.api.consent;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Append-only. The latest row per (senior, purpose) is the consent currently in force. */
@Entity
@Table(name = "consent_records")
public class ConsentRecord {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    @Enumerated(EnumType.STRING)
    private ConsentPurpose purpose;
    private String status;
    private String grantedByType;
    private String method;
    private String evidenceRef;
    private String scriptVersion;
    private String guardianName;
    private String notes;
    private UUID recordedBy;
    private Instant recordedAt;
    private Instant createdAt = Instant.now();

    protected ConsentRecord() {}

    public ConsentRecord(UUID seniorId, ConsentPurpose purpose, String status, String grantedByType, String method,
                         String evidenceRef, String scriptVersion, String guardianName, String notes, UUID recordedBy,
                         Instant recordedAt) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.purpose = purpose;
        this.status = status;
        this.grantedByType = grantedByType;
        this.method = method;
        this.evidenceRef = evidenceRef;
        this.scriptVersion = scriptVersion;
        this.guardianName = guardianName;
        this.notes = notes;
        this.recordedBy = recordedBy;
        this.recordedAt = recordedAt;
    }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public ConsentPurpose getPurpose() { return purpose; }
    public String getStatus() { return status; }
    public String getGrantedByType() { return grantedByType; }
    public String getMethod() { return method; }
    public String getEvidenceRef() { return evidenceRef; }
    public String getScriptVersion() { return scriptVersion; }
    public String getGuardianName() { return guardianName; }
    public String getNotes() { return notes; }
    public UUID getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
