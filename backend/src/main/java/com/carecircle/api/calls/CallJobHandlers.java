package com.carecircle.api.calls;

import com.carecircle.api.jobs.JobHandler;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

@Configuration
class CallJobHandlers {
    @Bean
    JobHandler startCheckinHandler(CallEngine engine) {
        return handler(CallEngine.JOB_START, p -> engine.startCheckin(UUID.fromString(p.get("checkinId").asString())));
    }

    @Bean
    JobHandler placeCallHandler(CallEngine engine) {
        return handler(CallEngine.JOB_PLACE, p -> engine.placeCall(UUID.fromString(p.get("attemptId").asString())));
    }

    @Bean
    JobHandler callTimeoutHandler(CallEngine engine) {
        return handler(CallEngine.JOB_TIMEOUT, p -> engine.onTimeout(UUID.fromString(p.get("attemptId").asString())));
    }

    private interface Body { void run(JsonNode p) throws Exception; }

    private static JobHandler handler(String type, Body body) {
        return new JobHandler() {
            @Override public String type() { return type; }
            @Override public void handle(JsonNode payload) throws Exception { body.run(payload); }
        };
    }
}
