package com.carecircle.api.care;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** Deliberately minimal. Free text entered by family; never interpreted as a diagnosis. */
@Entity
@Table(name = "health_profiles")
public class HealthProfile {
    @Id
    private UUID elderlyProfileId;
    private String conditionsSummary;
    private String mobilityNotes;
    private String allergiesNotes;
    private String primaryDoctorName;
    private String primaryDoctorPhone;
    private String bloodGroup;
    private UUID updatedBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private Long version;

    protected HealthProfile() {}

    public HealthProfile(UUID seniorId) {
        this.elderlyProfileId = seniorId;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public void update(String conditions, String mobility, String allergies, String doctorName, String doctorPhone,
                       String bloodGroup, UUID by) {
        this.conditionsSummary = conditions;
        this.mobilityNotes = mobility;
        this.allergiesNotes = allergies;
        this.primaryDoctorName = doctorName;
        this.primaryDoctorPhone = doctorPhone;
        this.bloodGroup = bloodGroup;
        this.updatedBy = by;
    }

    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public String getConditionsSummary() { return conditionsSummary; }
    public String getMobilityNotes() { return mobilityNotes; }
    public String getAllergiesNotes() { return allergiesNotes; }
    public String getPrimaryDoctorName() { return primaryDoctorName; }
    public String getPrimaryDoctorPhone() { return primaryDoctorPhone; }
    public String getBloodGroup() { return bloodGroup; }
    public Instant getUpdatedAt() { return updatedAt; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Long getVersion() { return version; }
}
