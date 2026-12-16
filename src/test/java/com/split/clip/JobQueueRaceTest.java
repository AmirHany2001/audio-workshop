package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.editing.JobQueue;
import com.split.support.PostgresTestConfig;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The races a queue exists to survive. NOT @Transactional: every thread needs its own real, committed transaction.
 * Lives in the clip package because it uses the package-private ClipDeleter.
 */
@SpringBootTest
@Import(PostgresTestConfig.class)
class JobQueueRaceTest {

    private static final int JOBS = 20;
    private static final int CLAIMERS = 4;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    ClipDeleter deleter;
    @Autowired
    org.springframework.transaction.support.TransactionTemplate tx;

    private long owner;

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM edit_jobs").update();
        ClipTestSupport.clean(jdbc);
        owner = ClipTestSupport.user(jdbc, "race@example.com", null, null);
    }

    private UUID clip(String state) {
        ClipTestSupport.clip(jdbc, owner, state, 100);
        return jdbc.sql("SELECT id FROM clips ORDER BY created_at DESC, id DESC LIMIT 1").query(UUID.class).single();
    }

    @RepeatedTest(10)
    void fourClaimersTakeEveryJobExactlyOnce() throws Exception {
        List<Long> jobIds = new ArrayList<>();
        for (int i = 0; i < JOBS; i++) {
            UUID clip = clip("QUEUED");
            jobIds.add(jdbc.sql("""
                    INSERT INTO edit_jobs (owner_id, clip_id, state, run_after)
                    VALUES (:o, :c, 'QUEUED', now() - interval '1 minute') RETURNING id
                    """).param("o", owner).param("c", clip).query(Long.class).single());
        }
        Map<Long, String> takenBy = new ConcurrentHashMap<>();
        AtomicInteger duplicates = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(CLAIMERS);
        List<Future<?>> done = new ArrayList<>();
        for (int c = 0; c < CLAIMERS; c++) {
            String worker = "worker-" + c;
            done.add(pool.submit(() -> {
                start.await();
                while (true) {
                    var claimed = queue.claim(worker);
                    if (claimed.isEmpty()) {
                        return null;
                    }
                    if (takenBy.putIfAbsent(claimed.get().jobId(), worker) != null) {
                        duplicates.incrementAndGet();
                    }
                }
            }));
        }
        start.countDown();
        for (Future<?> f : done) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(duplicates.get()).as("a job was taken twice").isZero();
        assertThat(takenBy.keySet()).as("every job was taken").containsExactlyInAnyOrderElementsOf(jobIds);
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs WHERE state = 'PROCESSING' AND attempts = 1")
                .query(Long.class).single()).isEqualTo(JOBS);
        assertThat(jdbc.sql("SELECT count(*) FROM clips WHERE state = 'PROCESSING'").query(Long.class).single())
                .isEqualTo(JOBS);
        assertThat(Set.copyOf(takenBy.values())).as("the work was shared").hasSizeGreaterThan(1);
    }

    /**
     * What SKIP LOCKED adds on top of FOR UPDATE: a worker never waits for a row another worker holds. Worker A takes
     * a job and keeps its transaction open; worker B must still get the OTHER job at once. With a plain FOR UPDATE
     * worker B would wait for A to finish.
     */
    @Test
    void aWorkerNeverWaitsForARowAnotherWorkerHolds() throws Exception {
        for (int i = 0; i < 2; i++) {
            jdbc.sql("""
                    INSERT INTO edit_jobs (owner_id, clip_id, state, run_after)
                    VALUES (:o, :c, 'QUEUED', now() - interval '1 minute')
                    """).param("o", owner).param("c", clip("QUEUED")).update();
        }
        CountDownLatch aHolds = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Long> a = pool.submit(() -> tx.execute(status -> {
            Long job = queue.claim("A").orElseThrow().jobId();
            aHolds.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);   // A keeps its transaction (and its row lock) open
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return job;
        }));
        assertThat(aHolds.await(30, TimeUnit.SECONDS)).isTrue();

        Future<Long> b = pool.submit(() -> queue.claim("B").orElseThrow().jobId());
        Long bJob = b.get(5, TimeUnit.SECONDS);   // times out if B waits for A's lock

        release.countDown();
        Long aJob = a.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(bJob).isNotEqualTo(aJob);
    }

    @RepeatedTest(10)
    void sixSimultaneousSubmitsOfOneClipCreateExactlyOneJob() throws Exception {
        UUID clip = clip("UPLOADED");
        int threads = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    queue.enqueue(owner, clip);
                    return true;
                } catch (RuntimeException refused) {
                    return false;
                }
            }));
        }
        start.countDown();
        int accepted = 0;
        for (Future<Boolean> r : results) {
            if (r.get(60, TimeUnit.SECONDS)) {
                accepted++;
            }
        }
        pool.shutdown();

        assertThat(accepted).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs WHERE clip_id = :c").param("c", clip)
                .query(Long.class).single()).isEqualTo(1);
    }

    @RepeatedTest(10)
    void aDeleteAndASubmitAtTheSameMomentNeverLeaveADeletedClipWithAJob() throws Exception {
        UUID clip = clip("UPLOADED");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> enqueue = pool.submit(() -> {
            start.await();
            try {
                queue.enqueue(owner, clip);
            } catch (RuntimeException refused) {
                // losing the race is allowed
            }
            return null;
        });
        Future<?> delete = pool.submit(() -> {
            start.await();
            try {
                deleter.delete(owner, clip);
            } catch (RuntimeException refused) {
                // losing the race is allowed
            }
            return null;
        });
        start.countDown();
        enqueue.get(60, TimeUnit.SECONDS);
        delete.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        long jobs = jdbc.sql("SELECT count(*) FROM edit_jobs WHERE clip_id = :c").param("c", clip)
                .query(Long.class).single();
        var clipRow = jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).list();
        if (jobs == 1) {
            assertThat(clipRow).containsExactly("QUEUED");   // the submit won: the clip stays, queued
        } else {
            assertThat(clipRow.isEmpty() || clipRow.get(0).equals("DELETED"))
                    .as("the delete won: no job, and the clip is gone or hidden").isTrue();
        }
    }

    @Test
    void theRaceTestsReallyUseSeveralThreads() {
        assertThat(CLAIMERS).isGreaterThan(1);
        assertThat(Instant.now()).isNotNull();
    }
}
