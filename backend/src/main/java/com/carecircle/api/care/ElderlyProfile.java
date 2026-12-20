package com.carecircle.api.care;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "elderly_profiles")
public class ElderlyProfile {
    @Id
    private UUID id;
    private String fullName;
    private String preferredName;
    private String honorific;
    private LocalDate dateOfBirth;
    private String gender;
    @Column(name = "phone_e164")
    private String phoneE164;
    @Column(name = "alt_phone_e164")
    private String altPhoneE164;
    private String preferredLanguage;
    private String timezone = "Asia/Kolkata";
    @Column(name = "address_line1")
    private String addressLine1;
    @Column(name = "address_line2")
    private String addressLine2;
    private String locality;
    private String city;
    private String state;
    private String postalCode;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private String accessNotes;
    private String riskTier = "STANDARD";
    @Enumerated(EnumType.STRING)
    private SeniorStatus status = SeniorStatus.PENDING_CONSENT;
    private UUID userId;
    private UUID createdBy;
    private Instant deletedAt;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long version;

    protected ElderlyProfile() {}

    public ElderlyProfile(UUID createdBy) {
        this.id = UUID.randomUUID();
        this.createdBy = createdBy;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getFullName() { return fullName; }
    public void setFullName(String v) { fullName = v; }
    public String getPreferredName() { return preferredName; }
    public void setPreferredName(String v) { preferredName = v; }
    public String getHonorific() { return honorific; }
    public void setHonorific(String v) { honorific = v; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate v) { dateOfBirth = v; }
    public String getGender() { return gender; }
    public void setGender(String v) { gender = v; }
    public String getPhoneE164() { return phoneE164; }
    public void setPhoneE164(String v) { phoneE164 = v; }
    public String getAltPhoneE164() { return altPhoneE164; }
    public void setAltPhoneE164(String v) { altPhoneE164 = v; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String v) { preferredLanguage = v; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String v) { timezone = v; }
    public String getAddressLine1() { return addressLine1; }
    public void setAddressLine1(String v) { addressLine1 = v; }
    public String getAddressLine2() { return addressLine2; }
    public void setAddressLine2(String v) { addressLine2 = v; }
    public String getLocality() { return locality; }
    public void setLocality(String v) { locality = v; }
    public String getCity() { return city; }
    public void setCity(String v) { city = v; }
    public String getState() { return state; }
    public void setState(String v) { state = v; }
    public String getPostalCode() { return postalCode; }
    public void setPostalCode(String v) { postalCode = v; }
    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }
    public void setCoordinates(BigDecimal lat, BigDecimal lng) { latitude = lat; longitude = lng; }
    public String getAccessNotes() { return accessNotes; }
    public void setAccessNotes(String v) { accessNotes = v; }
    public String getRiskTier() { return riskTier; }
    public void setRiskTier(String v) { riskTier = v; }
    public SeniorStatus getStatus() { return status; }
    public void setStatus(SeniorStatus v) { status = v; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public boolean isDeleted() { return deletedAt != null; }
}
