package com.carecircle.api.jobs;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Polls the jobs table. Each job runs in its handler's own transaction; the queue bookkeeping is
 * committed separately so a failing handler can never lose the job.
 */
@Component
public class JobRunner {
    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final JobQueue queue;
    private final Map<String, JobHandler> handlers = new HashMap<>();
    private final ObjectMapper json;
    private final JobProperties props;
    private final String workerId;

    public JobRunner(JobQueue queue, List<JobHandler> handlerList, ObjectMapper json, JobProperties props) {
        this.queue = queue;
        this.json = json;
        this.props = props;
        for (JobHandler h : handlerList) {
            if (handlers.put(h.type(), h) != null) throw new IllegalStateException("Duplicate job handler " + h.type());
        }
        String host;
        try { host = InetAddress.getLocalHost().getHostName(); } catch (Exception e) { host = "unknown"; }
        this.workerId = props.workerId() != null && !props.workerId().isBlank() ? props.workerId()
                : host + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Scheduled(fixedDelayString = "${app.jobs.poll-millis:1000}")
    public void poll() {
        if (!props.enabled()) return;
        runOnce();
    }

    /** Claims and runs one batch. Returns the number of jobs processed. Public for tests. */
    public int runOnce() {
        List<JobQueue.Claimed> batch = queue.claim(workerId, props.batchSize(), props.leaseSeconds());
        for (JobQueue.Claimed job : batch) {
            JobHandler h = handlers.get(job.type());
            try {
                if (h == null) throw new IllegalStateException("No handler for job type " + job.type());
                h.handle(json.readTree(job.payload()));
                queue.complete(job.id(), workerId);
            } catch (Exception e) {
                boolean dead = queue.fail(job, workerId, e.getClass().getSimpleName() + ": " + e.getMessage());
                if (dead) {
                    // Phase 4 pages on-call for escalation-type dead jobs; until then this is an ERROR log.
                    log.error("Job {} ({}) is DEAD after {} attempts", job.id(), job.type(), job.attempts(), e);
                } else {
                    log.warn("Job {} ({}) failed attempt {}: {}", job.id(), job.type(), job.attempts(), e.getMessage());
                }
            }
        }
        return batch.size();
    }

    public String workerId() { return workerId; }
}
