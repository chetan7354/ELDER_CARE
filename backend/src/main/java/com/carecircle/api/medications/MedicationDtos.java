package com.carecircle.api.medications;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class MedicationDtos {
    private MedicationDtos() {}

    public static final String SLOT = "MORNING|AFTERNOON|EVENING";
    public static final String DOSE_STATUS = "TAKEN_CONFIRMED|NOT_TAKEN|UNSURE|SKIPPED_PER_DOCTOR|UNABLE_TO_CONFIRM";

    /** Dosage and instructions are copied from the prescription by an authorised person; stored and shown as written. */
    public record MedicationRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 120) String spokenName,
            @Size(max = 200) String dosageText,
            @Size(max = 500) String instructions,
            @Size(max = 120) String prescriberName,
            @Size(max = 20) @Pattern(regexp = "^$|^\\+?[0-9 -]{6,20}$", message = "must be a phone number") String prescriberPhone,
            @NotEmpty @Size(max = 3) List<@Pattern(regexp = SLOT) String> slots,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            Long version) {}

    public record StopRequest(@NotBlank @Size(max = 300) String reason) {}

    public record DoseRequest(@NotNull LocalDate doseDate, @NotNull @Pattern(regexp = SLOT) String slot,
                              @NotNull @Pattern(regexp = DOSE_STATUS) String status, @Size(max = 500) String note) {}

    public record MedicationView(UUID id, String name, String spokenName, String dosageText, String instructions,
                                 String prescriberName, String prescriberPhone, List<String> slots, LocalDate startDate,
                                 LocalDate endDate, String status, String stoppedReason, Instant updatedAt, long version) {}

    public record DoseView(UUID id, UUID medicationId, String medicationName, LocalDate doseDate, String slot, String status,
                           String source, String recordedByName, String note, Instant recordedAt) {}

    /** What the check-in conversation needs: no dosage, no instructions. */
    public record DueMedicine(UUID id, String spokenName) {}
}
