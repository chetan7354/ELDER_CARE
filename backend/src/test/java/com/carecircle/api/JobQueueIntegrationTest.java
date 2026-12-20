package com.carecircle.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.carecircle.api.jobs.JobQueue;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class JobQueueIntegrationTest extends IntegrationTestBase {
    @Autowired JobQueue queue;
    @Autowired TransactionTemplate tx;

    private void enqueue(String key) {
        tx.executeWithoutResult(s -> queue.enqueue("TEST", Map.of("k", key), clock.instant(), key, 3));
    }

    @Test
    void enqueueIsIdempotentByKey() {
        enqueue("same");
        enqueue("same");
        assertThat(jdbc.queryForObject("select count(*) from jobs", Long.class)).isEqualTo(1);
    }

    // Scenario 13: two workers never process the same job.
    @Test
    void concurrentWorkersNeverClaimTheSameJob() throws Exception {
        for (int i = 0; i < 50; i++) enqueue("job-" + i);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Callable<List<UUID>>> workers = List.of(1, 2, 3, 4).stream().<Callable<List<UUID>>>map(w -> () -> {
            go.await();
            List<UUID> mine = new java.util.ArrayList<>();
            List<JobQueue.Claimed> batch;
            while (!(batch = queue.claim("w" + w, 5, 60)).isEmpty()) batch.forEach(c -> mine.add(c.id()));
            return mine;
        }).toList();
        List<Future<List<UUID>>> futures = workers.stream().map(pool::submit).toList();
        go.countDown();
        Set<UUID> all = new HashSet<>();
        int total = 0;
        for (Future<List<UUID>> f : futures) {
            List<UUID> ids = f.get();
            total += ids.size();
            all.addAll(ids);
        }
        pool.shutdown();
        assertThat(total).isEqualTo(50);
        assertThat(all).hasSize(50);
    }

    @Test
    void crashedWorkersLeaseExpiresAndJobIsReclaimed() {
        enqueue("lease");
        assertThat(queue.claim("dead-worker", 10, 60)).hasSize(1);
        assertThat(queue.claim("other", 10, 60)).isEmpty();
        clock.advance(Duration.ofSeconds(61));
        assertThat(queue.claim("other", 10, 60)).hasSize(1);
    }

    @Test
    void failingJobRetriesWithBackoffThenGoesDead() {
        enqueue("fails");
        for (int i = 1; i <= 3; i++) {
            List<JobQueue.Claimed> c = queue.claim("w", 10, 60);
            assertThat(c).hasSize(1);
            boolean dead = queue.fail(c.get(0), "w", "boom " + i);
            assertThat(dead).isEqualTo(i == 3);
            clock.advance(Duration.ofMinutes(10));
        }
        assertThat(queue.countDead()).isEqualTo(1);
        assertThat(queue.claim("w", 10, 60)).isEmpty();
    }
}
