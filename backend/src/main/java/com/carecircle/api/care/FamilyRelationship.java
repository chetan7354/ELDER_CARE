package com.carecircle.api.care;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "family_relationships")
public class FamilyRelationship {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    private UUID userId;
    private String relationship;
    private boolean isPrimary;
    private boolean canViewHealth;
    private boolean canManageMedications;
    private boolean canManageSchedule;
    private boolean canManageFamily;
    private boolean receivesAlerts = true;
    private int alertPriority = 100;
    private String status = "ACTIVE";
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long version;

    protected FamilyRelationship() {}

    public FamilyRelationship(UUID seniorId, UUID userId, String relationship) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.userId = userId;
        this.relationship = relationship;
    }

    public static FamilyRelationship primary(UUID seniorId, UUID userId, String relationship) {
        FamilyRelationship r = new FamilyRelationship(seniorId, userId, relationship);
        r.isPrimary = true;
        r.canViewHealth = true;
        r.canManageMedications = true;
        r.canManageSchedule = true;
        r.canManageFamily = true;
        r.receivesAlerts = true;
        r.alertPriority = 1;
        return r;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public void setPermissions(boolean health, boolean meds, boolean schedule, boolean family, boolean alerts) {
        this.canViewHealth = health;
        this.canManageMedications = meds;
        this.canManageSchedule = schedule;
        this.canManageFamily = family;
        this.receivesAlerts = alerts;
    }

    public void remove() { this.status = "REMOVED"; }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public UUID getUserId() { return userId; }
    public String getRelationship() { return relationship; }
    public void setRelationship(String r) { relationship = r; }
    public boolean isPrimary() { return isPrimary; }
    public boolean canViewHealth() { return canViewHealth; }
    public boolean canManageMedications() { return canManageMedications; }
    public boolean canManageSchedule() { return canManageSchedule; }
    public boolean canManageFamily() { return canManageFamily; }
    public boolean receivesAlerts() { return receivesAlerts; }
    public int getAlertPriority() { return alertPriority; }
    public void setAlertPriority(int p) { alertPriority = p; }
    public String getStatus() { return status; }
    public long getVersion() { return version; }
}
