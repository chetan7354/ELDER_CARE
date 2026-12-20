package com.carecircle.api.care;

import com.carecircle.api.common.Phone;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class SeniorDtos {
    private SeniorDtos() {}

    public static final String LANGUAGES = "hi|en|hinglish";
    public static final String RELATIONSHIPS = "SON|DAUGHTER|SPOUSE|SIBLING|GRANDCHILD|RELATIVE|FRIEND|NEIGHBOUR|GUARDIAN|OTHER";

    public record Address(
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 120) String locality,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 100) String state,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be a 6-digit PIN code") String postalCode,
            @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude) {}

    public record CreateSeniorRequest(
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Size(max = 100) String preferredName,
            @Size(max = 30) String honorific,
            @Past LocalDate dateOfBirth,
            @Pattern(regexp = "FEMALE|MALE|OTHER|UNDISCLOSED") String gender,
            @NotBlank @Pattern(regexp = Phone.E164, message = "must be in international format, e.g. +919876543210") String phone,
            @Pattern(regexp = Phone.E164, message = "must be in international format") String altPhone,
            @NotBlank @Pattern(regexp = LANGUAGES) String preferredLanguage,
            @Size(max = 64) String timezone,
            @NotNull @Valid Address address,
            @Size(max = 1000) String accessNotes,
            @NotBlank @Pattern(regexp = RELATIONSHIPS) String yourRelationship) {}

    /** All fields optional; only non-null fields change. Version guards against lost updates. */
    public record UpdateSeniorRequest(
            @NotNull Long version,
            @Size(min = 1, max = 200) String fullName,
            @Size(min = 1, max = 100) String preferredName,
            @Size(max = 30) String honorific,
            @Past LocalDate dateOfBirth,
            @Pattern(regexp = "FEMALE|MALE|OTHER|UNDISCLOSED") String gender,
            @Pattern(regexp = Phone.E164) String phone,
            @Pattern(regexp = Phone.E164) String altPhone,
            @Pattern(regexp = LANGUAGES) String preferredLanguage,
            @Size(max = 64) String timezone,
            @Valid Address address,
            @Size(max = 1000) String accessNotes,
            @Pattern(regexp = "STANDARD|HIGH") String riskTier) {}

    public record SeniorSummary(UUID id, String fullName, String preferredName, String honorific, String city,
                                String preferredLanguage, SeniorStatus status, String riskTier, String myRelationship,
                                boolean iAmPrimary) {}

    public record SeniorDetail(UUID id, String fullName, String preferredName, String honorific, LocalDate dateOfBirth,
                               String gender, String phone, String altPhone, String preferredLanguage, String timezone,
                               Address address, String accessNotes, String riskTier, SeniorStatus status,
                               Instant createdAt, Instant updatedAt, long version, MyAccess myAccess) {}

    public record MyAccess(String relationship, boolean isPrimary, boolean canViewHealth, boolean canManageMedications,
                           boolean canManageSchedule, boolean canManageFamily, boolean receivesAlerts, boolean staff) {}

    public record HealthProfileRequest(
            Long version,
            @Size(max = 2000) String conditionsSummary,
            @Size(max = 1000) String mobilityNotes,
            @Size(max = 1000) String allergiesNotes,
            @Size(max = 200) String primaryDoctorName,
            @Pattern(regexp = Phone.E164) String primaryDoctorPhone,
            @Pattern(regexp = "A\\+|A-|B\\+|B-|AB\\+|AB-|O\\+|O-") String bloodGroup) {}

    public record HealthProfileResponse(UUID seniorId, String conditionsSummary, String mobilityNotes, String allergiesNotes,
                                        String primaryDoctorName, String primaryDoctorPhone, String bloodGroup,
                                        Instant updatedAt, Long version) {}

    public record EmergencyContactRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = Phone.E164) String phone,
            @NotBlank @Size(max = 50) String relationship,
            Boolean trustedLocalContact,
            Boolean hasKeyAccess,
            Integer priority,
            @Size(max = 500) String notes,
            Boolean contactHasAgreed) {
        public boolean trusted() { return Boolean.TRUE.equals(trustedLocalContact); }
        public boolean agreed() { return Boolean.TRUE.equals(contactHasAgreed); }
    }

    public record EmergencyContactResponse(UUID id, String name, String phone, String relationship,
                                           boolean trustedLocalContact, boolean hasKeyAccess, int priority, String notes,
                                           Instant consentObtainedAt) {}
}
