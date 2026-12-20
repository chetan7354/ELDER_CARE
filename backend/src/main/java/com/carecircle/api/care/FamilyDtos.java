package com.carecircle.api.care;

import com.carecircle.api.common.Phone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class FamilyDtos {
    private FamilyDtos() {}

    public record FamilyMember(UUID relationshipId, UUID userId, String fullName, String email, String phone,
                               String relationship, boolean isPrimary, boolean canViewHealth, boolean canManageMedications,
                               boolean canManageSchedule, boolean canManageFamily, boolean receivesAlerts,
                               int alertPriority, long version) {}

    public record UpdateMemberRequest(
            @NotNull Long version,
            @Pattern(regexp = SeniorDtos.RELATIONSHIPS) String relationship,
            @NotNull Boolean canViewHealth,
            @NotNull Boolean canManageMedications,
            @NotNull Boolean canManageSchedule,
            @NotNull Boolean canManageFamily,
            @NotNull Boolean receivesAlerts,
            @Min(1) @Max(1000) Integer alertPriority) {}

    public record CreateInvitationRequest(
            @Email @Size(max = 254) String email,
            @Pattern(regexp = Phone.E164) String phone,
            @NotBlank @Pattern(regexp = SeniorDtos.RELATIONSHIPS) String relationship,
            Boolean canViewHealth,
            Boolean canManageMedications,
            Boolean canManageSchedule,
            Boolean canManageFamily,
            Boolean receivesAlerts) {
        // Optional booleans: absent means false (alerts default to true).
        public boolean health() { return Boolean.TRUE.equals(canViewHealth); }
        public boolean meds() { return Boolean.TRUE.equals(canManageMedications); }
        public boolean schedule() { return Boolean.TRUE.equals(canManageSchedule); }
        public boolean family() { return Boolean.TRUE.equals(canManageFamily); }
        public boolean alerts() { return receivesAlerts == null || receivesAlerts; }
    }

    /**
     * The raw token is returned exactly once, to the inviter, who shares the link themselves.
     * Email/SMS delivery of invitations needs a provider (see docs/IMPLEMENTATION_PLAN.md).
     */
    public record CreatedInvitation(UUID id, String token, Instant expiresAt, String deliveryNote) {}

    public record InvitationView(UUID id, String email, String phone, String relationship, String state,
                                 boolean canViewHealth, boolean canManageMedications, boolean canManageSchedule,
                                 boolean canManageFamily, boolean receivesAlerts, Instant createdAt, Instant expiresAt) {}

    public record InvitationPreview(String seniorPreferredName, String invitedByName, String relationship, String state,
                                    Instant expiresAt) {}

    public record AcceptInvitationRequest(@NotBlank @Size(max = 200) String token) {}
}
