package com.carecircle.api.sos;

import com.carecircle.api.common.Phone;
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

public final class SosDtos {
    private SosDtos() {}

    private static final String NEEDS = "ANYONE|HOSPITAL_RIDE|AMBULANCE";

    /** seniorId = null means "for me, where I am now". Location may be missing: the request is still recorded. */
    public record StartRequest(
            UUID seniorId,
            @NotNull @Pattern(regexp = NEEDS) String need,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(0) @Max(10000000) Integer accuracyM,
            @Pattern(regexp = Phone.E164, message = "must be in international format, e.g. +919876543210") String contactPhone) {}

    public record PointRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(0) @Max(10000000) Integer accuracyM) {}

    public record ButtonStartRequest(
            @NotBlank @Size(max = 200) String token,
            @NotNull @Pattern(regexp = NEEDS) String need,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(0) @Max(10000000) Integer accuracyM) {}

    public record ButtonRequest(@NotBlank @Size(max = 200) String token) {}

    /** What the parent's phone shows: whose button it is, and the running (or just finished) request. */
    public record ButtonView(String personName, SosView current) {}

    /** The link's secret is returned once, when it is made. */
    public record ButtonCreated(String token) {}

    public record ButtonStatus(boolean active, Instant createdAt, Instant lastOpenedAt) {}

    /**
     * The helper who accepted. Phone is shared while they are helping. Position is shared only while they
     * are on the way, and is what their own phone last reported.
     */
    public record HelperView(String name, String kind, String phone, boolean hasVehicle, int distanceMeters, Integer etaMinutesEstimate,
                             Double latitude, Double longitude, Instant locationUpdatedAt, Instant acceptedAt, Instant arrivedAt) {}

    /** The person's (or their family's, or the care team's) view of one emergency. */
    public record SosView(UUID id, String reference, String status, String source, String need, String personName, UUID seniorId,
                          UUID incidentId, Double latitude, Double longitude, String locationSource, Instant createdAt,
                          Instant searchUntil, int askedPeople, int askedHospitals, String safetyCode, HelperView helper,
                          String hospitalName, String outcome, Instant endedAt, String contactPhone) {}

    /** What a helper sees. Name, exact place and phone only after accepting and only while helping. */
    public record HelperJobView(UUID id, String status, String need, boolean forSenior, String area, int distanceMeters,
                                int etaMinutesEstimate, Instant offeredAt, Instant acceptedAt, Instant arrivedAt, Instant endedAt,
                                String personName, Double latitude, Double longitude, String address, String accessNotes,
                                String contactPhone, String safetyCode, String hospitalName) {}

    public record ToHospitalRequest(@Size(max = 200) String hospitalName) {}

    public record CompleteRequest(
            @NotNull @Pattern(regexp = "HELPED_AT_PLACE|REACHED_HOSPITAL|HANDED_TO_AMBULANCE|PERSON_NOT_FOUND|FALSE_ALARM") String outcome,
            @Size(max = 1000) String note) {}

    public record CloseRequest(@NotBlank @Size(max = 1000) String note) {}
}
