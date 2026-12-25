package com.carecircle.api.dispatch;

import com.carecircle.api.dispatch.DispatchDtos.*;
import com.carecircle.api.dispatch.ResponderDtos.*;
import com.carecircle.api.identity.CurrentUserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class DispatchController {
    private final ResponderService responders;
    private final DispatchService dispatch;
    private final CurrentUserService current;

    public DispatchController(ResponderService responders, DispatchService dispatch, CurrentUserService current) {
        this.responders = responders;
        this.dispatch = dispatch;
        this.current = current;
    }

    // ----- responder (self) -----
    @GetMapping("/responder/me")
    public ResponderProfile me() { return responders.me(current.require()); }

    @PutMapping("/responder/me/availability")
    public ResponderProfile availability(@Valid @RequestBody AvailabilityRequest req) { return responders.setAvailability(current.require(), req); }

    @PutMapping("/responder/me/location")
    public ResponderProfile location(@Valid @RequestBody LocationRequest req) { return responders.setLocation(current.require(), req); }

    @PutMapping("/responder/me/radius")
    public ResponderProfile radius(@Valid @RequestBody RadiusRequest req) { return responders.setRadius(current.require(), req); }

    @PutMapping("/responder/me/vehicle")
    public ResponderProfile vehicle(@Valid @RequestBody VehicleRequest req) { return responders.setVehicle(current.require(), req); }

    @GetMapping("/responder/visits")
    public List<VisitView> visits() { return dispatch.myVisits(current.require()); }

    @PostMapping("/responder/visits/{id}/accept")
    public VisitView accept(@PathVariable UUID id) { return dispatch.accept(current.require(), id); }

    @PostMapping("/responder/visits/{id}/decline")
    public VisitView decline(@PathVariable UUID id, @Valid @RequestBody DeclineRequest req) { return dispatch.decline(current.require(), id, req); }

    @PostMapping("/responder/visits/{id}/withdraw")
    public VisitView withdraw(@PathVariable UUID id, @Valid @RequestBody DeclineRequest req) { return dispatch.withdraw(current.require(), id, req); }

    @PostMapping("/responder/visits/{id}/arrive")
    public VisitView arrive(@PathVariable UUID id) { return dispatch.arrive(current.require(), id); }

    @PostMapping("/responder/visits/{id}/complete")
    public VisitView complete(@PathVariable UUID id, @Valid @RequestBody CompleteRequest req) { return dispatch.complete(current.require(), id, req); }

    // ----- care team -----
    @GetMapping("/admin/responders")
    public List<ResponderAdminView> list() { return responders.list(current.require()); }

    @PostMapping("/admin/responders/{id}/verification")
    public ResponderAdminView verify(@PathVariable UUID id, @Valid @RequestBody VerifyRequest req) { return responders.verify(current.require(), id, req); }

    @PostMapping("/incidents/{id}/dispatch/retry")
    public void retry(@PathVariable UUID id) { dispatch.retry(current.require(), id); }
}
