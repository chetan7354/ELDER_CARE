package com.carecircle.api.dispatch;

import com.carecircle.api.jobs.JobHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
class DispatchExpireJob implements JobHandler {
    private final DispatchService service;

    DispatchExpireJob(DispatchService service) { this.service = service; }

    @Override public String type() { return DispatchService.JOB_EXPIRE; }

    @Override public void handle(JsonNode p) {
        service.onOffersExpired(UUID.fromString(p.get("incidentId").asString()), p.get("wave").asInt());
    }
}

@Component
class DispatchArrivalCheckJob implements JobHandler {
    private final DispatchService service;

    DispatchArrivalCheckJob(DispatchService service) { this.service = service; }

    @Override public String type() { return DispatchService.JOB_ARRIVAL_CHECK; }

    @Override public void handle(JsonNode p) {
        service.onArrivalCheck(UUID.fromString(p.get("offerId").asString()));
    }
}
