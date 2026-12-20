package com.carecircle.api.care;

import com.carecircle.api.care.FamilyDtos.*;
import com.carecircle.api.care.SeniorDtos.*;
import com.carecircle.api.identity.CurrentUserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class SeniorController {
    private final SeniorService seniors;
    private final FamilyService family;
    private final CurrentUserService current;

    public SeniorController(SeniorService seniors, FamilyService family, CurrentUserService current) {
        this.seniors = seniors;
        this.family = family;
        this.current = current;
    }

    @PostMapping("/seniors")
    @ResponseStatus(HttpStatus.CREATED)
    public SeniorDetail create(@Valid @RequestBody CreateSeniorRequest req) {
        return seniors.create(current.require(), req);
    }

    @GetMapping("/seniors")
    public List<SeniorSummary> list() {
        return seniors.list(current.require());
    }

    @GetMapping("/seniors/{id}")
    public SeniorDetail get(@PathVariable UUID id) {
        return seniors.get(current.require(), id);
    }

    @PatchMapping("/seniors/{id}")
    public SeniorDetail update(@PathVariable UUID id, @Valid @RequestBody UpdateSeniorRequest req) {
        return seniors.update(current.require(), id, req);
    }

    @GetMapping("/seniors/{id}/health-profile")
    public HealthProfileResponse health(@PathVariable UUID id) {
        return seniors.getHealth(current.require(), id);
    }

    @PutMapping("/seniors/{id}/health-profile")
    public HealthProfileResponse putHealth(@PathVariable UUID id, @Valid @RequestBody HealthProfileRequest req) {
        return seniors.putHealth(current.require(), id, req);
    }

    @GetMapping("/seniors/{id}/family")
    public List<FamilyMember> familyMembers(@PathVariable UUID id) {
        return family.members(current.require(), id);
    }

    @PatchMapping("/seniors/{id}/family/{relationshipId}")
    public FamilyMember updateMember(@PathVariable UUID id, @PathVariable UUID relationshipId,
                                     @Valid @RequestBody UpdateMemberRequest req) {
        return family.updateMember(current.require(), id, relationshipId, req);
    }

    @DeleteMapping("/seniors/{id}/family/{relationshipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(@PathVariable UUID id, @PathVariable UUID relationshipId) {
        family.removeMember(current.require(), id, relationshipId);
    }

    @PostMapping("/seniors/{id}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedInvitation invite(@PathVariable UUID id, @Valid @RequestBody CreateInvitationRequest req) {
        return family.invite(current.require(), id, req);
    }

    @GetMapping("/seniors/{id}/invitations")
    public List<InvitationView> invitations(@PathVariable UUID id) {
        return family.listInvitations(current.require(), id);
    }

    @DeleteMapping("/seniors/{id}/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID id, @PathVariable UUID invitationId) {
        family.revokeInvitation(current.require(), id, invitationId);
    }

    @PostMapping("/invitations/preview")
    public InvitationPreview preview(@Valid @RequestBody AcceptInvitationRequest req) {
        return family.preview(current.require(), req.token());
    }

    @PostMapping("/invitations/accept")
    public FamilyMember accept(@Valid @RequestBody AcceptInvitationRequest req) {
        return family.accept(current.require(), req.token());
    }

    @GetMapping("/seniors/{id}/emergency-contacts")
    public List<EmergencyContactResponse> contacts(@PathVariable UUID id) {
        return family.listContacts(current.require(), id);
    }

    @PostMapping("/seniors/{id}/emergency-contacts")
    @ResponseStatus(HttpStatus.CREATED)
    public EmergencyContactResponse addContact(@PathVariable UUID id, @Valid @RequestBody EmergencyContactRequest req) {
        return family.addContact(current.require(), id, req);
    }

    @DeleteMapping("/seniors/{id}/emergency-contacts/{contactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteContact(@PathVariable UUID id, @PathVariable UUID contactId) {
        family.deleteContact(current.require(), id, contactId);
    }
}
