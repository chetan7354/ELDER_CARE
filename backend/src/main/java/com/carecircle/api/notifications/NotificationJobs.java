package com.carecircle.api.notifications;

import com.carecircle.api.jobs.JobHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
class NotificationJobs implements JobHandler {
    private final NotificationService service;

    NotificationJobs(NotificationService service) { this.service = service; }

    @Override public String type() { return NotificationService.JOB_EMAIL; }

    @Override public void handle(JsonNode p) throws Exception {
        service.sendEmail(UUID.fromString(p.get("notificationId").asString()));
    }
}
