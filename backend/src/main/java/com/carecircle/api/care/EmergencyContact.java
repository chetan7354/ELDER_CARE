package com.carecircle.api.care;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A non-account contact such as a neighbour who can do a welfare check. */
@Entity
@Table(name = "emergency_contacts")
public class EmergencyContact {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    private String name;
    @Column(name = "phone_e164")
    private String phoneE164;
    private String relationship;
    private boolean isTrustedLocalContact;
    private boolean hasKeyAccess;
    private int priority = 100;
    private String notes;
    private Instant consentObtainedAt;
    private Instant deletedAt;
    private UUID createdBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected EmergencyContact() {}

    public EmergencyContact(UUID seniorId, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.createdBy = createdBy;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public void delete(Instant now) { deletedAt = now; }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public String getPhoneE164() { return phoneE164; }
    public void setPhoneE164(String v) { phoneE164 = v; }
    public String getRelationship() { return relationship; }
    public void setRelationship(String v) { relationship = v; }
    public boolean isTrustedLocalContact() { return isTrustedLocalContact; }
    public void setTrustedLocalContact(boolean v) { isTrustedLocalContact = v; }
    public boolean hasKeyAccess() { return hasKeyAccess; }
    public void setKeyAccess(boolean v) { hasKeyAccess = v; }
    public int getPriority() { return priority; }
    public void setPriority(int v) { priority = v; }
    public String getNotes() { return notes; }
    public void setNotes(String v) { notes = v; }
    public Instant getConsentObtainedAt() { return consentObtainedAt; }
    public void setConsentObtainedAt(Instant v) { consentObtainedAt = v; }
}
