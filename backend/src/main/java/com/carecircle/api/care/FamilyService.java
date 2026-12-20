package com.carecircle.api.care;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.FamilyDtos.*;
import com.carecircle.api.care.SeniorDtos.EmergencyContactRequest;
import com.carecircle.api.care.SeniorDtos.EmergencyContactResponse;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.SecurityProperties;
import com.carecircle.api.identity.TokenHasher;
import com.carecircle.api.identity.User;
import com.carecircle.api.identity.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FamilyService {
    private final FamilyRelationshipRepository relationships;
    private final FamilyInvitationRepository invitations;
    private final EmergencyContactRepository contacts;
    private final ElderlyProfileRepository seniors;
    private final UserRepository users;
    private final AccessPolicy access;
    private final AuditService audit;
    private final SecurityProperties props;
    private final Clock clock;

    public FamilyService(FamilyRelationshipRepository relationships, FamilyInvitationRepository invitations,
                         EmergencyContactRepository contacts, ElderlyProfileRepository seniors, UserRepository users,
                         AccessPolicy access, AuditService audit, SecurityProperties props, Clock clock) {
        this.relationships = relationships;
        this.invitations = invitations;
        this.contacts = contacts;
        this.seniors = seniors;
        this.users = users;
        this.access = access;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public List<FamilyMember> members(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.VIEW);
        return relationships.findActiveForSenior(seniorId).stream().map(this::toMember).toList();
    }

    @Transactional
    public FamilyMember updateMember(User user, UUID seniorId, UUID relationshipId, UpdateMemberRequest req) {
        access.require(user, seniorId, Capability.MANAGE_FAMILY);
        FamilyRelationship r = activeRelationship(seniorId, relationshipId);
        if (!Objects.equals(req.version(), r.getVersion())) {
            throw ApiException.conflict("STALE_UPDATE", "This member was changed by someone else. Reload and try again.");
        }
        if (r.isPrimary() && (!req.canManageFamily() || !req.receivesAlerts())) {
            throw ApiException.badRequest("PRIMARY_REQUIRED_PERMISSIONS",
                    "The primary family member must keep family management and alerts");
        }
        r.setPermissions(req.canViewHealth(), req.canManageMedications(), req.canManageSchedule(),
                req.canManageFamily(), req.receivesAlerts());
        if (req.relationship() != null) r.setRelationship(req.relationship());
        if (req.alertPriority() != null) r.setAlertPriority(req.alertPriority());
        relationships.saveAndFlush(r);
        audit.record(Entry.of(user.getId(), "FAMILY_MEMBER_UPDATED", "family_relationship", r.getId(), seniorId)
                .withDetails(Map.of("canViewHealth", req.canViewHealth(), "canManageMedications", req.canManageMedications(),
                        "canManageSchedule", req.canManageSchedule(), "canManageFamily", req.canManageFamily(),
                        "receivesAlerts", req.receivesAlerts())));
        return toMember(r);
    }

    /** Managers can remove others; anyone can remove themselves. The primary member cannot be removed. */
    @Transactional
    public void removeMember(User user, UUID seniorId, UUID relationshipId) {
        var a = access.require(user, seniorId, Capability.VIEW);
        FamilyRelationship r = activeRelationship(seniorId, relationshipId);
        boolean self = r.getUserId().equals(user.getId());
        if (!self && !a.isStaff()) access.require(user, seniorId, Capability.MANAGE_FAMILY);
        if (r.isPrimary()) {
            throw ApiException.badRequest("CANNOT_REMOVE_PRIMARY",
                    "The primary family member cannot be removed. Contact support to transfer the primary role.");
        }
        r.remove();
        relationships.saveAndFlush(r);
        audit.record(Entry.of(user.getId(), self ? "FAMILY_MEMBER_LEFT" : "FAMILY_MEMBER_REMOVED",
                "family_relationship", r.getId(), seniorId));
    }

    @Transactional
    public CreatedInvitation invite(User user, UUID seniorId, CreateInvitationRequest req) {
        access.require(user, seniorId, Capability.MANAGE_FAMILY);
        if (req.email() == null && req.phone() == null) {
            throw ApiException.badRequest("CONTACT_REQUIRED", "Provide an email or phone for the person you are inviting");
        }
        String email = req.email() == null ? null : req.email().trim().toLowerCase(Locale.ROOT);
        String raw = TokenHasher.newToken();
        Instant exp = clock.instant().plus(props.invitationDays(), ChronoUnit.DAYS);
        FamilyInvitation inv = new FamilyInvitation(seniorId, user.getId(), email, req.phone(), req.relationship(),
                req.health(), req.meds(), req.schedule(), req.family(), req.alerts(), TokenHasher.hash(raw), exp);
        invitations.saveAndFlush(inv);
        audit.record(Entry.of(user.getId(), "FAMILY_INVITATION_CREATED", "family_invitation", inv.getId(), seniorId)
                .withDetails(Map.of("relationship", req.relationship())));
        return new CreatedInvitation(inv.getId(), raw, exp,
                "Share this invitation link with the person yourself. Automatic email/SMS delivery is not configured yet.");
    }

    @Transactional
    public List<InvitationView> listInvitations(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.MANAGE_FAMILY);
        Instant now = clock.instant();
        return invitations.findForSenior(seniorId).stream()
                .map(i -> new InvitationView(i.getId(), i.getEmail(), i.getPhoneE164(), i.getRelationship(), i.state(now),
                        i.canViewHealth(), i.canManageMedications(), i.canManageSchedule(), i.canManageFamily(),
                        i.receivesAlerts(), i.getCreatedAt(), i.getExpiresAt()))
                .toList();
    }

    @Transactional
    public void revokeInvitation(User user, UUID seniorId, UUID invitationId) {
        access.require(user, seniorId, Capability.MANAGE_FAMILY);
        FamilyInvitation inv = invitations.findById(invitationId)
                .filter(i -> i.getElderlyProfileId().equals(seniorId))
                .orElseThrow(() -> ApiException.notFound("Invitation"));
        if (!"PENDING".equals(inv.state(clock.instant()))) {
            throw ApiException.conflict("INVITATION_NOT_PENDING", "Only pending invitations can be revoked");
        }
        inv.revoke(clock.instant());
        invitations.saveAndFlush(inv);
        audit.record(Entry.of(user.getId(), "FAMILY_INVITATION_REVOKED", "family_invitation", inv.getId(), seniorId));
    }

    @Transactional
    public InvitationPreview preview(User user, String token) {
        FamilyInvitation inv = invitations.findByTokenHashForUpdate(TokenHasher.hash(token))
                .orElseThrow(() -> ApiException.notFound("Invitation"));
        ElderlyProfile senior = seniors.findLive(inv.getElderlyProfileId()).orElseThrow(() -> ApiException.notFound("Invitation"));
        String inviter = users.findById(inv.getInvitedBy()).map(User::getFullName).orElse("A family member");
        return new InvitationPreview(senior.getPreferredName(), inviter, inv.getRelationship(), inv.state(clock.instant()),
                inv.getExpiresAt());
    }

    /**
     * Accepting requires being signed in as a FAMILY user whose email/phone matches the invitation,
     * so a leaked link alone is not enough to gain access.
     */
    @Transactional
    public FamilyMember accept(User user, String token) {
        if (user.getRole() != Role.FAMILY) {
            throw ApiException.forbidden("Only family accounts can accept family invitations");
        }
        FamilyInvitation inv = invitations.findByTokenHashForUpdate(TokenHasher.hash(token))
                .orElseThrow(() -> ApiException.notFound("Invitation"));
        Instant now = clock.instant();
        String state = inv.state(now);
        if (!"PENDING".equals(state)) {
            throw ApiException.conflict("INVITATION_" + state, "This invitation is " + state.toLowerCase(Locale.ROOT));
        }
        boolean emailMatches = inv.getEmail() != null && user.getEmail() != null
                && inv.getEmail().equalsIgnoreCase(user.getEmail());
        boolean phoneMatches = inv.getPhoneE164() != null && inv.getPhoneE164().equals(user.getPhoneE164());
        if (!emailMatches && !phoneMatches) {
            audit.recordIndependently(Entry.of(user.getId(), "FAMILY_INVITATION_MISMATCH", "family_invitation", inv.getId(),
                    inv.getElderlyProfileId()));
            throw ApiException.forbidden("This invitation was sent to a different email or phone number");
        }
        UUID seniorId = inv.getElderlyProfileId();
        seniors.findLive(seniorId).orElseThrow(() -> ApiException.notFound("Invitation"));
        if (relationships.findActive(seniorId, user.getId()).isPresent()) {
            throw ApiException.conflict("ALREADY_FAMILY", "You are already connected to this person");
        }
        FamilyRelationship r = new FamilyRelationship(seniorId, user.getId(), inv.getRelationship());
        r.setPermissions(inv.canViewHealth(), inv.canManageMedications(), inv.canManageSchedule(), inv.canManageFamily(),
                inv.receivesAlerts());
        relationships.saveAndFlush(r);
        inv.accept(user.getId(), now);
        invitations.saveAndFlush(inv);
        audit.record(Entry.of(user.getId(), "FAMILY_INVITATION_ACCEPTED", "family_invitation", inv.getId(), seniorId));
        return toMember(r);
    }

    // ---- Emergency / trusted local contacts ----

    @Transactional
    public List<EmergencyContactResponse> listContacts(User user, UUID seniorId) {
        access.require(user, seniorId, Capability.VIEW);
        return contacts.findLiveForSenior(seniorId).stream().map(FamilyService::toContact).toList();
    }

    @Transactional
    public EmergencyContactResponse addContact(User user, UUID seniorId, EmergencyContactRequest req) {
        access.require(user, seniorId, Capability.MANAGE_CONTACTS);
        if (req.trusted() && !req.agreed()) {
            throw ApiException.badRequest("CONTACT_AGREEMENT_REQUIRED",
                    "A trusted local contact must have agreed to be contacted for welfare checks");
        }
        EmergencyContact c = new EmergencyContact(seniorId, user.getId());
        c.setName(req.name().trim());
        c.setPhoneE164(req.phone());
        c.setRelationship(req.relationship().trim());
        c.setTrustedLocalContact(req.trusted());
        c.setKeyAccess(Boolean.TRUE.equals(req.hasKeyAccess()));
        c.setPriority(req.priority() == null ? 100 : req.priority());
        c.setNotes(SeniorService.blankToNull(req.notes()));
        if (req.agreed()) c.setConsentObtainedAt(clock.instant());
        contacts.saveAndFlush(c);
        audit.record(Entry.of(user.getId(), "EMERGENCY_CONTACT_ADDED", "emergency_contact", c.getId(), seniorId));
        return toContact(c);
    }

    @Transactional
    public void deleteContact(User user, UUID seniorId, UUID contactId) {
        access.require(user, seniorId, Capability.MANAGE_CONTACTS);
        EmergencyContact c = contacts.findLive(seniorId, contactId).orElseThrow(() -> ApiException.notFound("Contact"));
        c.delete(clock.instant());
        contacts.saveAndFlush(c);
        audit.record(Entry.of(user.getId(), "EMERGENCY_CONTACT_DELETED", "emergency_contact", c.getId(), seniorId));
    }

    private FamilyRelationship activeRelationship(UUID seniorId, UUID relationshipId) {
        return relationships.findById(relationshipId)
                .filter(r -> r.getElderlyProfileId().equals(seniorId) && "ACTIVE".equals(r.getStatus()))
                .orElseThrow(() -> ApiException.notFound("Family member"));
    }

    private FamilyMember toMember(FamilyRelationship r) {
        User u = users.findById(r.getUserId()).orElseThrow();
        return new FamilyMember(r.getId(), u.getId(), u.getFullName(), u.getEmail(), u.getPhoneE164(), r.getRelationship(),
                r.isPrimary(), r.canViewHealth(), r.canManageMedications(), r.canManageSchedule(), r.canManageFamily(),
                r.receivesAlerts(), r.getAlertPriority(), r.getVersion());
    }

    private static EmergencyContactResponse toContact(EmergencyContact c) {
        return new EmergencyContactResponse(c.getId(), c.getName(), c.getPhoneE164(), c.getRelationship(),
                c.isTrustedLocalContact(), c.hasKeyAccess(), c.getPriority(), c.getNotes(), c.getConsentObtainedAt());
    }
}
