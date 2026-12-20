package com.carecircle.api.incidents;

import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.incidents.IncidentDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class IncidentController {
    private final IncidentService service;
    private final CurrentUserService current;

    public IncidentController(IncidentService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/seniors/{seniorId}/incidents")
    public List<IncidentSummary> forSenior(@PathVariable UUID seniorId, @RequestParam(defaultValue = "30") int days) {
        return service.forSenior(current.require(), seniorId, days);
    }

    @PostMapping("/seniors/{seniorId}/incidents/visit-request")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDetail requestVisit(@PathVariable UUID seniorId, @Valid @RequestBody FamilyVisitRequest req) {
        return service.familyRequestVisit(current.require(), seniorId, req);
    }

    @GetMapping("/incidents/{id}")
    public IncidentDetail detail(@PathVariable UUID id) {
        return service.detail(current.require(), id);
    }

    @PostMapping("/incidents/{id}/family-response")
    public IncidentDetail familyResponse(@PathVariable UUID id, @Valid @RequestBody FamilyResponseRequest req) {
        return service.familyRespond(current.require(), id, req);
    }

    @GetMapping("/ops/incidents")
    public List<IncidentSummary> open() {
        return service.openForStaff(current.require());
    }

    @PostMapping("/incidents/{id}/assign")
    public IncidentDetail assign(@PathVariable UUID id) {
        return service.assignToMe(current.require(), id);
    }

    @PostMapping("/incidents/{id}/notes")
    public IncidentDetail note(@PathVariable UUID id, @Valid @RequestBody NoteRequest req) {
        return service.addNote(current.require(), id, req);
    }

    @PostMapping("/incidents/{id}/resolve")
    public IncidentDetail resolve(@PathVariable UUID id, @Valid @RequestBody ResolveRequest req) {
        return service.resolve(current.require(), id, req);
    }
}
