package com.carecircle.api.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the owner (an ADMIN account) sees and sends. */
public final class OwnerDtos {
    private OwnerDtos() {}

    public record Overview(long families, long parents, long parentsWithCalls, long helpers, long helpersVerified, long helpersPending,
                           long hospitals, long hospitalsVerified, long hospitalsPending, long onDuty, long team, long blocked,
                           long newThisWeek, long liveEmergencies, long openAlerts) {}

    public record ParentLine(UUID id, String name, String city, String relationship, boolean primary, String status) {}

    public record HelperLine(UUID responderId, String organisationName, String city, String verificationStatus, String verificationNote,
                             String verifiedByName, Instant verifiedAt, boolean onDuty, boolean hasVehicle, long completedJobs) {}

    /** kind: FAMILY, HELPER, HOSPITAL or TEAM. */
    public record AccountView(UUID id, String kind, String role, String fullName, String email, String phone, String status,
                              Instant createdAt, Instant lastLoginAt, boolean self, List<ParentLine> parents, HelperLine helper) {}

    public record AccountPage(List<AccountView> items, long total, int page, int pageSize) {}

    /** Something that must be finished before the account can be blocked or deleted. */
    public record Blocker(String text, String link) {}

    public record ParentEffect(UUID id, String name) {}

    public record HandOver(UUID parentId, String parentName, String newPrimaryName) {}

    /** What deleting would do, worked out by the same code that does it. */
    public record DeletionPreview(UUID id, String fullName, List<Blocker> blockers, List<ParentEffect> parentsErased,
                                  List<HandOver> handOvers) {}

    /** parentsErased repeats what the owner was shown; if it has changed since, nothing is deleted. */
    public record DeleteAccountRequest(@NotBlank @Size(max = 500) String reason, @NotNull List<UUID> parentsErased) {}
}
