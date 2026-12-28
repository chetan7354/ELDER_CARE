package com.carecircle.api.wellness;

import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.wellness.WellnessDtos.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/wellness")
public class WellnessController {
    private final WellnessService service;
    private final CurrentUserService current;

    public WellnessController(WellnessService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping
    public WellnessView view(@RequestParam(defaultValue = "7") int days) {
        return service.view(current.require(), days);
    }

    @PostMapping("/consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void agree(@Valid @RequestBody ConsentRequest req) {
        service.agree(current.require(), req);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw() {
        service.withdrawAndErase(current.require());
    }

    @PostMapping("/moods")
    @ResponseStatus(HttpStatus.CREATED)
    public MoodSaved addMood(@Valid @RequestBody MoodRequest req) {
        return service.addMood(current.require(), req);
    }

    @DeleteMapping("/moods/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMood(@PathVariable UUID id) {
        service.deleteMood(current.require(), id);
    }
}
