package com.carecircle.api.dispatch;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class ResponderDtos {
    private ResponderDtos() {}

    /** The responder's own profile. Location is what their phone reported, with its time and accuracy. */
    public record ResponderProfile(UUID id, String fullName, String phone, String city, String verificationStatus,
                                   String verificationNote, double serviceRadiusKm, boolean available,
                                   Double latitude, Double longitude, Integer locationAccuracyM, Instant locationUpdatedAt,
                                   boolean locationFresh, String kind, String organisationName, boolean hasVehicle) {}

    public record VehicleRequest(@NotNull Boolean hasVehicle) {}

    public record AvailabilityRequest(@NotNull Boolean available) {}

    public record LocationRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(0) @Max(100000) Integer accuracyM) {}

    public record RadiusRequest(@NotNull @DecimalMin("0.5") @DecimalMax("25") Double serviceRadiusKm) {}

    /** Care-team view for verification. */
    public record ResponderAdminView(UUID id, String fullName, String email, String phone, String city, String verificationStatus,
                                     String verificationNote, String verifiedByName, Instant verifiedAt, boolean available,
                                     Instant locationUpdatedAt, Instant createdAt, long completedVisits,
                                     String kind, String organisationName, boolean hasVehicle) {}

    public record VerifyRequest(
            @NotNull @Pattern(regexp = "VERIFIED|SUSPENDED|REJECTED") String status,
            @NotBlank @Size(max = 1000) String note) {}
}
