package com.carecircle.api.consent;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ConsentDtos {
    private ConsentDtos() {}

    public record RecordConsentRequest(
            @NotNull ConsentPurpose purpose,
            @NotBlank @Pattern(regexp = "GRANTED|WITHDRAWN|DENIED") String status,
            @NotBlank @Pattern(regexp = "SENIOR|LEGAL_GUARDIAN") String grantedByType,
            @NotBlank @Pattern(regexp = "VERBAL_CALL|WRITTEN") String method,
            @NotBlank @Size(max = 200) String evidenceRef,
            @Size(max = 50) String scriptVersion,
            @Size(max = 200) String guardianName,
            @Size(max = 1000) String notes) {}

    public record ConsentEntry(UUID id, ConsentPurpose purpose, String status, String grantedByType, String method,
                               String evidenceRef, String scriptVersion, String guardianName, String notes,
                               UUID recordedBy, Instant recordedAt) {}

    public record PurposeState(ConsentPurpose purpose, String status, Instant since) {}

    public record ConsentOverview(UUID seniorId, String seniorStatus, List<PurposeState> current, List<ConsentEntry> history) {}
}
