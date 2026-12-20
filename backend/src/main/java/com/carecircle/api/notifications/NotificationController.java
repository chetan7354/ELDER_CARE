package com.carecircle.api.notifications;

import com.carecircle.api.identity.CurrentUserService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/notifications")
public class NotificationController {
    private final NotificationService service;
    private final CurrentUserService current;

    public NotificationController(NotificationService service, CurrentUserService current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping
    public List<NotificationService.InboxItem> inbox(@RequestParam(defaultValue = "30") int limit) {
        return service.inbox(current.require(), limit);
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable UUID id) {
        service.markRead(current.require(), id);
    }
}
