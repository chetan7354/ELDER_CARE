package com.carecircle.api.care;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "family_invitations")
public class FamilyInvitation {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    private UUID invitedBy;
    private String email;
    @Column(name = "phone_e164")
    private String phoneE164;
    private String relationship;
    private boolean canViewHealth;
    private boolean canManageMedications;
    private boolean canManageSchedule;
    private boolean canManageFamily;
    private boolean receivesAlerts = true;
    private String tokenHash;
    private Instant expiresAt;
    private Instant acceptedAt;
    private UUID acceptedBy;
    private Instant revokedAt;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected FamilyInvitation() {}

    public FamilyInvitation(UUID seniorId, UUID invitedBy, String email, String phone, String relationship,
                            boolean health, boolean meds, boolean schedule, boolean family, boolean alerts,
                            String tokenHash, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.invitedBy = invitedBy;
        this.email = email;
        this.phoneE164 = phone;
        this.relationship = relationship;
        this.canViewHealth = health;
        this.canManageMedications = meds;
        this.canManageSchedule = schedule;
        this.canManageFamily = family;
        this.receivesAlerts = alerts;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public String state(Instant now) {
        if (acceptedAt != null) return "ACCEPTED";
        if (revokedAt != null) return "REVOKED";
        if (!expiresAt.isAfter(now)) return "EXPIRED";
        return "PENDING";
    }

    public void accept(UUID userId, Instant now) { acceptedAt = now; acceptedBy = userId; }
    public void revoke(Instant now) { revokedAt = now; }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public UUID getInvitedBy() { return invitedBy; }
    public String getEmail() { return email; }
    public String getPhoneE164() { return phoneE164; }
    public String getRelationship() { return relationship; }
    public boolean canViewHealth() { return canViewHealth; }
    public boolean canManageMedications() { return canManageMedications; }
    public boolean canManageSchedule() { return canManageSchedule; }
    public boolean canManageFamily() { return canManageFamily; }
    public boolean receivesAlerts() { return receivesAlerts; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
