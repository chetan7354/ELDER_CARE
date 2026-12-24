package com.carecircle.api.dispatch;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class DispatchDtos {
    private DispatchDtos() {}

    /**
     * One offer on an incident's timeline. Distance is straight-line ("approx.") from the responder's
     * last reported location. Family members see a short name only; the care team sees the phone.
     */
    public record OfferView(UUID id, int wave, int rank, String responderName, String responderPhone, int distanceMeters,
                            String status, Instant offeredAt, Instant expiresAt, Instant respondedAt, Instant arrivedAt,
                            Instant completedAt, String outcome, String outcomeNote, String reason) {}

    /**
     * What a responder sees. Before accepting: only the area, the distance and why (no address, no name).
     * After accepting, while the visit is live: address, how to address the person, access notes, phone.
     * After the visit: the address is gone again.
     */
    public record VisitView(UUID id, String status, String reason, String priority, String area, int distanceMeters,
                            int etaMinutesEstimate, Instant offeredAt, Instant expiresAt, Instant respondedAt, Instant arrivedAt,
                            Instant completedAt, String outcome,
                            String seniorName, String addressLine1, String addressLine2, String accessNotes, String seniorPhone,
                            String emergencyNote) {}

    public record DeclineRequest(@Size(max = 300) String reason) {}

    public record CompleteRequest(
            @NotNull @Pattern(regexp = "SAFE_AND_WELL|NEEDS_HELP|EMERGENCY_SERVICES_CALLED|NO_ANSWER_AT_DOOR|WRONG_ADDRESS") String outcome,
            @Size(max = 1000) String note) {}
}
