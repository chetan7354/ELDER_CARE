package com.carecircle.api.medications;

import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.medications.MedicationDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/seniors/{seniorId}/medications")
public class MedicationController {
    private final MedicationService service;
    private final CurrentUserService current;

    public MedicationController(MedicationService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping
    public List<MedicationView> list(@PathVariable UUID seniorId) {
        return service.list(current.require(), seniorId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MedicationView create(@PathVariable UUID seniorId, @Valid @RequestBody MedicationRequest req) {
        return service.create(current.require(), seniorId, req);
    }

    @PutMapping("/{medId}")
    public MedicationView update(@PathVariable UUID seniorId, @PathVariable UUID medId, @Valid @RequestBody MedicationRequest req) {
        return service.update(current.require(), seniorId, medId, req);
    }

    @PostMapping("/{medId}/stop")
    public MedicationView stop(@PathVariable UUID seniorId, @PathVariable UUID medId, @Valid @RequestBody StopRequest req) {
        return service.stop(current.require(), seniorId, medId, req);
    }

    @GetMapping("/history")
    public List<DoseView> history(@PathVariable UUID seniorId, @RequestParam(defaultValue = "7") int days) {
        return service.history(current.require(), seniorId, days);
    }

    @PostMapping("/{medId}/doses")
    public DoseView recordDose(@PathVariable UUID seniorId, @PathVariable UUID medId, @Valid @RequestBody DoseRequest req) {
        return service.recordDose(current.require(), seniorId, medId, req);
    }
}
