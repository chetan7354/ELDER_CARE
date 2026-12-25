package com.carecircle.api.sos;

import com.carecircle.api.jobs.JobHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
class SosJobs implements JobHandler {
    private final SosService service;

    SosJobs(SosService service) { this.service = service; }

    @Override public String type() { return SosService.JOB_ROUND; }

    @Override public void handle(JsonNode p) {
        service.onRoundDue(UUID.fromString(p.get("sosId").asString()), p.get("round").asInt());
    }
}
