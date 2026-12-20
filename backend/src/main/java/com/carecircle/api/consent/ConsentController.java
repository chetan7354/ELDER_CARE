package com.carecircle.api.consent;

import com.carecircle.api.consent.ConsentDtos.ConsentOverview;
import com.carecircle.api.consent.ConsentDtos.RecordConsentRequest;
import com.carecircle.api.identity.CurrentUserService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/seniors/{id}/consents")
public class ConsentController {
    private final ConsentService consents;
    private final CurrentUserService current;

    public ConsentController(ConsentService consents, CurrentUserService current) {
        this.consents = consents;
        this.current = current;
    }

    @GetMapping
    public ConsentOverview get(@PathVariable UUID id) {
        return consents.get(current.require(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConsentOverview record(@PathVariable UUID id, @Valid @RequestBody RecordConsentRequest req) {
        return consents.record(current.require(), id, req);
    }
}
