package com.carecircle.api.dashboard;

import com.carecircle.api.identity.CurrentUserService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/family")
public class FamilyDashboardController {
    private final FamilyDashboardService service;
    private final CurrentUserService current;

    public FamilyDashboardController(FamilyDashboardService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/dashboard")
    public List<FamilyDashboardService.SeniorToday> dashboard() {
        return service.forFamily(current.require());
    }
}
