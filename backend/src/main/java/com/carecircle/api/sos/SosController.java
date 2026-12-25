package com.carecircle.api.sos;

import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.sos.SosDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class SosController {
    private final SosService sos;
    private final SosHelperService helpers;
    private final SosButtonService buttons;
    private final CurrentUserService current;

    public SosController(SosService sos, SosHelperService helpers, SosButtonService buttons, CurrentUserService current) {
        this.sos = sos;
        this.helpers = helpers;
        this.buttons = buttons;
        this.current = current;
    }

    // ----- the person, or their family -----
    @PostMapping("/sos")
    @ResponseStatus(HttpStatus.CREATED)
    public SosView start(@Valid @RequestBody StartRequest req) { return sos.start(current.require(), req); }

    @GetMapping("/sos/active")
    public List<SosView> active() { return sos.active(current.require()); }

    @GetMapping("/sos/{id}")
    public SosView get(@PathVariable UUID id) { return sos.get(current.require(), id); }

    @PutMapping("/sos/{id}/location")
    public SosView location(@PathVariable UUID id, @Valid @RequestBody PointRequest req) { return sos.setLocation(current.require(), id, req); }

    @PostMapping("/sos/{id}/cancel")
    public SosView cancel(@PathVariable UUID id) { return sos.cancel(current.require(), id); }

    @PostMapping("/sos/{id}/find-another")
    public SosView findAnother(@PathVariable UUID id) { return sos.findAnother(current.require(), id); }

    // ----- the parent's no-login button (the token is the credential; sent in the body so it is never logged in a URL) -----
    @GetMapping("/seniors/{seniorId}/sos-button")
    public ButtonStatus buttonStatus(@PathVariable UUID seniorId) { return buttons.status(current.require(), seniorId); }

    @PostMapping("/seniors/{seniorId}/sos-button")
    @ResponseStatus(HttpStatus.CREATED)
    public ButtonCreated createButton(@PathVariable UUID seniorId) { return buttons.create(current.require(), seniorId); }

    @DeleteMapping("/seniors/{seniorId}/sos-button")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeButton(@PathVariable UUID seniorId) { buttons.revoke(current.require(), seniorId); }

    @PostMapping("/sos-button/view")
    public ButtonView buttonView(@Valid @RequestBody ButtonRequest req) { return buttons.view(req.token()); }

    @PostMapping("/sos-button/start")
    public ButtonView buttonStart(@Valid @RequestBody ButtonStartRequest req) { return buttons.start(req); }

    @PostMapping("/sos-button/cancel")
    public ButtonView buttonCancel(@Valid @RequestBody ButtonRequest req) { return buttons.cancel(req.token()); }

    @PostMapping("/sos-button/find-another")
    public ButtonView buttonFindAnother(@Valid @RequestBody ButtonRequest req) { return buttons.findAnother(req.token()); }

    // ----- helpers: people and hospitals -----
    @GetMapping("/responder/sos")
    public List<HelperJobView> jobs() { return helpers.jobs(current.require()); }

    @PostMapping("/responder/sos/{id}/accept")
    public HelperJobView accept(@PathVariable UUID id) { return helpers.accept(current.require(), id); }

    @PostMapping("/responder/sos/{id}/decline")
    public HelperJobView decline(@PathVariable UUID id) { return helpers.decline(current.require(), id); }

    @PostMapping("/responder/sos/{id}/withdraw")
    public HelperJobView withdraw(@PathVariable UUID id) { return helpers.withdraw(current.require(), id); }

    @PostMapping("/responder/sos/{id}/arrive")
    public HelperJobView arrive(@PathVariable UUID id) { return helpers.arrive(current.require(), id); }

    @PostMapping("/responder/sos/{id}/to-hospital")
    public HelperJobView toHospital(@PathVariable UUID id, @Valid @RequestBody ToHospitalRequest req) { return helpers.toHospital(current.require(), id, req); }

    @PostMapping("/responder/sos/{id}/complete")
    public HelperJobView complete(@PathVariable UUID id, @Valid @RequestBody CompleteRequest req) { return helpers.complete(current.require(), id, req); }

    // ----- care team -----
    @GetMapping("/ops/sos")
    public List<SosView> opsList() { return sos.forStaff(current.require()); }

    @PostMapping("/ops/sos/{id}/close")
    public SosView close(@PathVariable UUID id, @Valid @RequestBody CloseRequest req) { return sos.closeByStaff(current.require(), id, req); }
}
