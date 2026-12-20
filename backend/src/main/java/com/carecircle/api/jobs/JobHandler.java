package com.carecircle.api.jobs;

import tools.jackson.databind.JsonNode;

/**
 * A handler must be idempotent: jobs are delivered at least once (a crash after the work but before
 * the job is marked DONE re-runs it). Re-read state and check it before acting.
 */
public interface JobHandler {
    String type();
    void handle(JsonNode payload) throws Exception;
}
