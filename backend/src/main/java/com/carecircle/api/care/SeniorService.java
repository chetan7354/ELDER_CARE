package com.carecircle.api.care;

import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.care.AccessPolicy.Access;
import com.carecircle.api.care.AccessPolicy.Capability;
import com.carecircle.api.care.SeniorDtos.*;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeniorService {
    private final ElderlyProfileRepository seniors;
    private final FamilyRelationshipRepository relationships;
    private final HealthProfileRepository health;
    private final AccessPolicy access;
    private final AuditService audit;

    public SeniorService(ElderlyProfileRepository seniors, FamilyRelationshipRepository relationships,
                         HealthProfileRepository health, AccessPolicy access, AuditService audit) {
        this.seniors = seniors;
        this.relationships = relationships;
        this.health = health;
        this.access = access;
        this.audit = audit;
    }

    /**
     * Family member adds a parent. The profile starts PENDING_CONSENT: nothing is scheduled until the
     * senior (or a legal guardian) consents, which staff record separately.
     */
    @Transactional
    public SeniorDetail create(User user, CreateSeniorRequest req) {
        if (user.getRole() != Role.FAMILY) {
            throw ApiException.forbidden("Only family accounts can add a senior in this version");
        }
        if (seniors.findLiveByPhone(req.phone()).isPresent()) {
            throw ApiException.conflict("SENIOR_PHONE_EXISTS",
                    "This phone number is already registered. If this is your parent, ask the existing family member to invite you.");
        }
        ElderlyProfile p = new ElderlyProfile(user.getId());
        p.setFullName(req.fullName().trim());
        p.setPreferredName(req.preferredName().trim());
        p.setHonorific(blankToNull(req.honorific()));
        p.setDateOfBirth(req.dateOfBirth());
        p.setGender(req.gender());
        p.setPhoneE164(req.phone());
        p.setAltPhoneE164(req.altPhone());
        p.setPreferredLanguage(req.preferredLanguage());
        p.setTimezone(validZone(req.timezone() == null ? "Asia/Kolkata" : req.timezone()));
        applyAddress(p, req.address());
        p.setAccessNotes(blankToNull(req.accessNotes()));
        seniors.saveAndFlush(p);
        FamilyRelationship rel = FamilyRelationship.primary(p.getId(), user.getId(), req.yourRelationship());
        relationships.saveAndFlush(rel);
        audit.record(Entry.of(user.getId(), "SENIOR_CREATED", "elderly_profile", p.getId(), p.getId()));
        return detail(new Access(p, java.util.Optional.of(rel), user));
    }

    @Transactional(readOnly = true)
    public List<SeniorSummary> list(User user) {
        if (user.getRole() == Role.FAMILY) {
            List<SeniorSummary> out = new ArrayList<>();
            for (ElderlyProfile p : seniors.findForFamilyUser(user.getId())) {
                FamilyRelationship r = relationships.findActive(p.getId(), user.getId()).orElseThrow();
                out.add(summary(p, r.getRelationship(), r.isPrimary()));
            }
            return out;
        }
        if (user.getRole().isStaff()) {
            return seniors.findRecentForStaff().stream().map(p -> summary(p, null, false)).toList();
        }
        return List.of();
    }

    @Transactional
    public SeniorDetail get(User user, UUID id) {
        Access a = access.require(user, id, Capability.VIEW);
        if (a.isStaff()) access.require(user, id, Capability.VIEW_SENSITIVE_ADDRESS);
        return detail(a);
    }

    @Transactional
    public SeniorDetail update(User user, UUID id, UpdateSeniorRequest req) {
        Access a = access.require(user, id, Capability.EDIT_PROFILE);
        ElderlyProfile p = a.senior();
        if (!Objects.equals(req.version(), p.getVersion())) {
            throw ApiException.conflict("STALE_UPDATE", "This profile was changed by someone else. Reload and try again.");
        }
        List<String> changed = new ArrayList<>();
        if (req.fullName() != null) { p.setFullName(req.fullName().trim()); changed.add("fullName"); }
        if (req.preferredName() != null) { p.setPreferredName(req.preferredName().trim()); changed.add("preferredName"); }
        if (req.honorific() != null) { p.setHonorific(blankToNull(req.honorific())); changed.add("honorific"); }
        if (req.dateOfBirth() != null) { p.setDateOfBirth(req.dateOfBirth()); changed.add("dateOfBirth"); }
        if (req.gender() != null) { p.setGender(req.gender()); changed.add("gender"); }
        if (req.phone() != null && !req.phone().equals(p.getPhoneE164())) {
            seniors.findLiveByPhone(req.phone()).ifPresent(other -> {
                throw ApiException.conflict("SENIOR_PHONE_EXISTS", "This phone number is already registered");
            });
            p.setPhoneE164(req.phone());
            changed.add("phone");
        }
        if (req.altPhone() != null) { p.setAltPhoneE164(req.altPhone()); changed.add("altPhone"); }
        if (req.preferredLanguage() != null) { p.setPreferredLanguage(req.preferredLanguage()); changed.add("preferredLanguage"); }
        if (req.timezone() != null) { p.setTimezone(validZone(req.timezone())); changed.add("timezone"); }
        if (req.address() != null) { applyAddress(p, req.address()); changed.add("address"); }
        if (req.accessNotes() != null) { p.setAccessNotes(blankToNull(req.accessNotes())); changed.add("accessNotes"); }
        if (req.riskTier() != null) { p.setRiskTier(req.riskTier()); changed.add("riskTier"); }
        seniors.saveAndFlush(p);
        audit.record(Entry.of(user.getId(), "SENIOR_UPDATED", "elderly_profile", p.getId(), p.getId())
                .withDetails(Map.of("fields", changed)));
        return detail(a);
    }

    @Transactional
    public HealthProfileResponse getHealth(User user, UUID id) {
        access.require(user, id, Capability.VIEW_HEALTH);
        if (user.getRole() == Role.FAMILY) {
            audit.record(Entry.of(user.getId(), "HEALTH_PROFILE_VIEWED", "health_profile", id, id));
        }
        return health.findById(id).map(SeniorService::toResponse)
                .orElse(new HealthProfileResponse(id, null, null, null, null, null, null, null, null));
    }

    @Transactional
    public HealthProfileResponse putHealth(User user, UUID id, HealthProfileRequest req) {
        access.require(user, id, Capability.EDIT_HEALTH);
        HealthProfile hp = health.findById(id).orElse(null);
        if (hp == null) {
            hp = new HealthProfile(id);
        } else if (!Objects.equals(req.version(), hp.getVersion())) {
            throw ApiException.conflict("STALE_UPDATE", "The health profile was changed by someone else. Reload and try again.");
        }
        hp.update(blankToNull(req.conditionsSummary()), blankToNull(req.mobilityNotes()), blankToNull(req.allergiesNotes()),
                blankToNull(req.primaryDoctorName()), req.primaryDoctorPhone(), req.bloodGroup(), user.getId());
        hp = health.saveAndFlush(hp);
        // Field names only — never the health content itself.
        audit.record(Entry.of(user.getId(), "HEALTH_PROFILE_UPDATED", "health_profile", id, id));
        return toResponse(hp);
    }

    private SeniorDetail detail(Access a) {
        ElderlyProfile p = a.senior();
        boolean canSeeAccessNotes = a.isStaff()
                || a.relationship().map(r -> AccessPolicy.familyAllows(r, Capability.EDIT_PROFILE)).orElse(false);
        MyAccess my = a.relationship()
                .map(r -> new MyAccess(r.getRelationship(), r.isPrimary(), r.canViewHealth(), r.canManageMedications(),
                        r.canManageSchedule(), r.canManageFamily(), r.receivesAlerts(), false))
                .orElse(new MyAccess(null, false, false, false, false, false, false, true));
        return new SeniorDetail(p.getId(), p.getFullName(), p.getPreferredName(), p.getHonorific(), p.getDateOfBirth(),
                p.getGender(), p.getPhoneE164(), p.getAltPhoneE164(), p.getPreferredLanguage(), p.getTimezone(),
                new Address(p.getAddressLine1(), p.getAddressLine2(), p.getLocality(), p.getCity(), p.getState(),
                        p.getPostalCode(), p.getLatitude(), p.getLongitude()),
                canSeeAccessNotes ? p.getAccessNotes() : null, p.getRiskTier(), p.getStatus(), p.getCreatedAt(),
                p.getUpdatedAt(), p.getVersion(), my);
    }

    private static SeniorSummary summary(ElderlyProfile p, String rel, boolean primary) {
        return new SeniorSummary(p.getId(), p.getFullName(), p.getPreferredName(), p.getHonorific(), p.getCity(),
                p.getPreferredLanguage(), p.getStatus(), p.getRiskTier(), rel, primary);
    }

    private static HealthProfileResponse toResponse(HealthProfile h) {
        return new HealthProfileResponse(h.getElderlyProfileId(), h.getConditionsSummary(), h.getMobilityNotes(),
                h.getAllergiesNotes(), h.getPrimaryDoctorName(), h.getPrimaryDoctorPhone(), h.getBloodGroup(),
                h.getUpdatedAt(), h.getVersion());
    }

    private static void applyAddress(ElderlyProfile p, Address a) {
        p.setAddressLine1(a.line1().trim());
        p.setAddressLine2(blankToNull(a.line2()));
        p.setLocality(blankToNull(a.locality()));
        p.setCity(a.city().trim());
        p.setState(a.state().trim());
        p.setPostalCode(a.postalCode());
        // Coordinates only when supplied by a real geocoder or device; never invented.
        p.setCoordinates(a.latitude(), a.longitude());
    }

    private static String validZone(String tz) {
        try {
            return ZoneId.of(tz).getId();
        } catch (DateTimeException e) {
            throw ApiException.badRequest("INVALID_TIMEZONE", "Unknown timezone: " + tz);
        }
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
