package com.carecircle.api.jobs;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Durable job queue in PostgreSQL. Enqueue joins the caller's transaction, so a job exists if and only
 * if the business change that created it committed. Idempotency keys make repeated enqueues harmless.
 */
@Service
public class JobQueue {
    public record Claimed(UUID id, String type, String payload, int attempts, int maxAttempts) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public JobQueue(JdbcClient jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** @return true if a new job was created, false if one with this key already existed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean enqueue(String type, Map<String, ?> payload, Instant runAt, String idempotencyKey, int maxAttempts) {
        int n = jdbc.sql("""
                insert into jobs (id, type, payload, run_at, idempotency_key, max_attempts)
                values (:id, :type, cast(:payload as jsonb), :runAt, :key, :max)
                on conflict (idempotency_key) do nothing
                """)
                .param("id", UUID.randomUUID())
                .param("type", type)
                .param("payload", json.writeValueAsString(payload))
                .param("runAt", java.sql.Timestamp.from(runAt))
                .param("key", idempotencyKey)
                .param("max", maxAttempts)
                .update();
        return n == 1;
    }

    public boolean enqueue(String type, Map<String, ?> payload, Instant runAt, String idempotencyKey) {
        return enqueue(type, payload, runAt, idempotencyKey, 5);
    }

    /**
     * Claims due jobs, plus RUNNING jobs whose lease expired (their worker died). SKIP LOCKED means two
     * workers never claim the same row.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Claimed> claim(String workerId, int limit, long leaseSeconds) {
        Instant now = clock.instant();
        return jdbc.sql("""
                update jobs j set status = 'RUNNING', attempts = j.attempts + 1, locked_by = :worker,
                       locked_until = :until, updated_at = now()
                where j.id in (
                    select id from jobs
                    where (status = 'READY' and run_at <= :now) or (status = 'RUNNING' and locked_until < :now)
                    order by run_at
                    limit :limit
                    for update skip locked)
                returning j.id, j.type, j.payload::text as payload, j.attempts, j.max_attempts
                """)
                .param("worker", workerId)
                .param("until", java.sql.Timestamp.from(now.plusSeconds(leaseSeconds)))
                .param("now", java.sql.Timestamp.from(now))
                .param("limit", limit)
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getString("type"),
                        rs.getString("payload"), rs.getInt("attempts"), rs.getInt("max_attempts")))
                .list();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(UUID id, String workerId) {
        jdbc.sql("update jobs set status = 'DONE', locked_until = null, updated_at = now() where id = :id and locked_by = :w and status = 'RUNNING'")
                .param("id", id).param("w", workerId).update();
    }

    /** Retries with exponential backoff, or moves to DEAD when attempts are exhausted. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean fail(Claimed job, String workerId, String error) {
        boolean dead = job.attempts() >= job.maxAttempts();
        long backoff = Math.min(300, (long) Math.pow(2, job.attempts()) * 5);
        jdbc.sql("""
                update jobs set status = :status, run_at = :runAt, locked_until = null, last_error = :err, updated_at = now()
                where id = :id and locked_by = :w and status = 'RUNNING'
                """)
                .param("status", dead ? "DEAD" : "READY")
                .param("runAt", java.sql.Timestamp.from(clock.instant().plusSeconds(backoff)))
                .param("err", error == null ? "unknown" : error.substring(0, Math.min(error.length(), 2000)))
                .param("id", job.id()).param("w", workerId)
                .update();
        return dead;
    }

    public long countDead() {
        return jdbc.sql("select count(*) from jobs where status = 'DEAD'").query(Long.class).single();
    }

    /** Jobs due more than the given seconds ago and still not done: the overdue watchdog's input. */
    public long countOverdue(long seconds) {
        return jdbc.sql("select count(*) from jobs where status in ('READY','RUNNING') and run_at < :t")
                .param("t", java.sql.Timestamp.from(clock.instant().minusSeconds(seconds)))
                .query(Long.class).single();
    }
}
