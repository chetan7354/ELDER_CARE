package com.carecircle.api.care;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.StaffPermission;
import com.carecircle.api.identity.User;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The single place that decides who may see or change a senior's data.
 *
 * Family members need an ACTIVE relationship row; anything else gets 404 so we don't reveal which
 * seniors exist. Staff may view profiles (audited); health data additionally needs HEALTH_DATA.
 */
@Service
public class AccessPolicy {
    public enum Capability { VIEW, EDIT_PROFILE, VIEW_HEALTH, EDIT_HEALTH, MANAGE_FAMILY, MANAGE_CONTACTS, VIEW_SENSITIVE_ADDRESS }

    private final ElderlyProfileRepository seniors;
    private final FamilyRelationshipRepository relationships;
    private final AuditService audit;

    public AccessPolicy(ElderlyProfileRepository seniors, FamilyRelationshipRepository relationships, AuditService audit) {
        this.seniors = seniors;
        this.relationships = relationships;
        this.audit = audit;
    }

    public record Access(ElderlyProfile senior, Optional<FamilyRelationship> relationship, User user) {
        public boolean isStaff() { return user.getRole().isStaff(); }
    }

    /** Loads the senior and checks the capability. Must be called inside a transaction (staff reads are audited). */
    public Access require(User user, UUID seniorId, Capability cap) {
        ElderlyProfile senior = seniors.findLive(seniorId).orElseThrow(() -> ApiException.notFound("Senior"));
        if (user.getRole() == Role.FAMILY) {
            FamilyRelationship rel = relationships.findActive(seniorId, user.getId())
                    .orElseThrow(() -> ApiException.notFound("Senior"));
            if (!familyAllows(rel, cap)) {
                throw ApiException.forbidden("Your family role does not allow this. Ask the primary family member.");
            }
            return new Access(senior, Optional.of(rel), user);
        }
        if (user.getRole().isStaff()) {
            if ((cap == Capability.VIEW_HEALTH || cap == Capability.EDIT_HEALTH) && !user.hasPermission(StaffPermission.HEALTH_DATA)) {
                throw ApiException.forbidden("Health data requires the HEALTH_DATA permission");
            }
            if (cap == Capability.VIEW_HEALTH || cap == Capability.VIEW_SENSITIVE_ADDRESS) {
                audit.record(Entry.of(user.getId(), "STAFF_SENSITIVE_READ", "elderly_profile", seniorId, seniorId)
                        .withDetails(Map.of("capability", cap.name())));
            }
            return new Access(senior, Optional.empty(), user);
        }
        // SENIOR and RESPONDER self-service arrives in later phases; deny by default.
        throw ApiException.notFound("Senior");
    }

    static boolean familyAllows(FamilyRelationship r, Capability cap) {
        return switch (cap) {
            case VIEW -> true;
            case VIEW_SENSITIVE_ADDRESS -> true;
            case EDIT_PROFILE -> r.isPrimary() || r.canManageFamily();
            case VIEW_HEALTH -> r.canViewHealth();
            case EDIT_HEALTH -> r.canViewHealth() && (r.isPrimary() || r.canManageMedications());
            case MANAGE_FAMILY -> r.isPrimary() || r.canManageFamily();
            case MANAGE_CONTACTS -> r.isPrimary() || r.canManageFamily();
        };
    }
}
