package com.carecircle.api.incidents;

import com.carecircle.api.jobs.JobHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
class IncidentJobs implements JobHandler {
    private final IncidentService service;

    IncidentJobs(IncidentService service) { this.service = service; }

    @Override public String type() { return IncidentService.JOB_ESCALATE; }

    @Override public void handle(JsonNode p) {
        service.onEscalationDue(UUID.fromString(p.get("incidentId").asString()));
    }
}
