package com.carecircle.api.incidents;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class IncidentDtos {
    private IncidentDtos() {}

    public record IncidentSummary(UUID id, String reference, UUID seniorId, String seniorName, String category, String priority,
                                  String status, String triggerSource, Instant createdAt, Instant escalateAt, Instant escalatedAt,
                                  String familyResponse, Instant familyResponseAt, String assignedToName, Instant resolvedAt,
                                  String resolutionOutcome) {}

    public record EventView(Instant at, String actor, String type, String note) {}

    public record IncidentDetail(IncidentSummary incident, String detail, boolean detailHidden, String resolutionNote,
                                 List<EventView> timeline, List<com.carecircle.api.notifications.NotificationService.DeliveryView> deliveries,
                                 String city, String phone, String dispatchStatus,
                                 List<com.carecircle.api.dispatch.DispatchDtos.OfferView> dispatch) {}

    public record FamilyResponseRequest(
            @NotNull @Pattern(regexp = "CONTACTED_SAFE|REQUEST_CALL_AGAIN|REQUEST_VISIT|ESCALATE_EMERGENCY") String action,
            @Size(max = 1000) String note) {}

    public record FamilyVisitRequest(@NotBlank @Size(max = 1000) String note) {}

    public record NoteRequest(@NotBlank @Size(max = 1000) String note) {}

    public record ResolveRequest(
            @NotNull @Pattern(regexp = "SAFE_CONFIRMED_BY_STAFF|HELP_ARRANGED|EMERGENCY_SERVICES_INVOLVED|FALSE_ALARM|OTHER") String outcome,
            @NotBlank @Size(max = 1000) String note) {}
}
