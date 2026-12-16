package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.clip.ClipErrorCode;
import com.split.platform.ApiException;
import com.split.support.PostgresTestConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/** enqueue and claim against real PostgreSQL. Not @Transactional: each call must really commit. */
@SpringBootTest
@Import({PostgresTestConfig.class, JobQueueTest.Listener.class})
class JobQueueTest {

    /** Records what listeners hear AFTER the commit. */
    @TestConfiguration
    static class Listener {
        static final List<JobQueued> HEARD = new CopyOnWriteArrayList<>();

        @Bean
        Object queuedRecorder() {
            return new Object() {
                @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
                void on(JobQueued event) {
                    HEARD.add(event);
                }
            };
        }
    }

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    Clock clock;
    @Autowired
    TransactionTemplate tx;

    private long alice;
    private long bob;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
        alice = JobTestSupport.user(jdbc, "alice@example.com");
        bob = JobTestSupport.user(jdbc, "bob@example.com");
        Listener.HEARD.clear();
    }

    private String clipState(UUID id) {
        return jdbc.sql("SELECT state FROM clips WHERE id = :id").param("id", id).query(String.class).single();
    }

    // ---- enqueue -------------------------------------------------------------------------------------------

    @Test
    void enqueueCreatesAWaitingJobAndQueuesTheClipTogether() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");

        Long jobId = queue.enqueue(alice, clip);

        assertThat(clipState(clip)).isEqualTo("QUEUED");
        var row = jdbc.sql("SELECT state, type, runner, attempts, clip_id FROM edit_jobs WHERE id = :id")
                .param("id", jobId).query((rs, n) -> rs.getString(1) + "/" + rs.getString(2) + "/" + rs.getString(3)
                        + "/" + rs.getInt(4) + "/" + rs.getObject(5)).single();
        assertThat(row).isEqualTo("QUEUED/EDIT/APP/0/" + clip);
    }

    @Test
    void onlyAnUploadedOrFinishedClipCanBeQueued() {
        for (String state : List.of("PENDING_UPLOAD", "QUEUED", "PROCESSING", "FAILED")) {
            UUID clip = JobTestSupport.clip(jdbc, alice, state);
            assertThatThrownBy(() -> queue.enqueue(alice, clip)).as(state).isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getErrorCode()).isEqualTo(ClipErrorCode.CLIP_NOT_READY);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single()).isZero();
    }

    @Test
    void someoneElsesClipLooksLikeAMissingOne() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");

        assertThatThrownBy(() -> queue.enqueue(bob, clip)).isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode()).isEqualTo(ClipErrorCode.CLIP_NOT_FOUND);
        assertThatThrownBy(() -> queue.enqueue(alice, UUID.randomUUID())).isInstanceOf(ApiException.class);
        assertThat(clipState(clip)).isEqualTo("UPLOADED");
    }

    @Test
    void aSecondSubmitIsRefused() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");
        queue.enqueue(alice, clip);

        assertThatThrownBy(() -> queue.enqueue(alice, clip)).isInstanceOf(ApiException.class);
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void theEventIsHeardAfterTheCommit() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");

        Long jobId = queue.enqueue(alice, clip);

        assertThat(Listener.HEARD).containsExactly(new JobQueued(jobId));
    }

    @Test
    void noEventIsHeardWhenTheTransactionRollsBack() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            queue.enqueue(alice, clip);
            throw new IllegalStateException("something later fails");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(Listener.HEARD).isEmpty();
        assertThat(clipState(clip)).isEqualTo("UPLOADED");
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single()).isZero();
    }

    // ---- claim ---------------------------------------------------------------------------------------------

    @Test
    void claimTakesTheJobMarksItAndMovesTheClip() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "QUEUED");
        long job = JobTestSupport.job(jdbc, alice, clip, "QUEUED", clock.instant().minusSeconds(5));

        var claimed = queue.claim("host-1").orElseThrow();

        assertThat(claimed.jobId()).isEqualTo(job);
        assertThat(claimed.clipId()).isEqualTo(clip);
        assertThat(claimed.ownerId()).isEqualTo(alice);
        assertThat(claimed.attempt()).isEqualTo(1);
        var row = jdbc.sql("SELECT state, attempts, locked_by, locked_at IS NOT NULL, started_at IS NOT NULL "
                        + "FROM edit_jobs WHERE id = :id").param("id", job)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getInt(2) + "/" + rs.getString(3) + "/" + rs.getBoolean(4)
                        + "/" + rs.getBoolean(5)).single();
        assertThat(row).isEqualTo("PROCESSING/1/host-1/true/true");
        assertThat(clipState(clip)).isEqualTo("PROCESSING");
    }

    @Test
    void claimOnAnEmptyQueueReturnsNothing() {
        assertThat(queue.claim("host-1")).isEmpty();
    }

    @Test
    void aJobIsClaimedOnlyOnce() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "QUEUED");
        JobTestSupport.job(jdbc, alice, clip, "QUEUED", clock.instant().minusSeconds(5));

        assertThat(queue.claim("a")).isPresent();
        assertThat(queue.claim("b")).isEmpty();
    }

    @Test
    void theOldestDueJobComesFirstAndAFutureJobWaits() {
        Instant now = clock.instant();
        UUID later = JobTestSupport.clip(jdbc, alice, "QUEUED");
        UUID older = JobTestSupport.clip(jdbc, alice, "QUEUED");
        UUID newer = JobTestSupport.clip(jdbc, alice, "QUEUED");
        UUID future = JobTestSupport.clip(jdbc, alice, "QUEUED");
        JobTestSupport.job(jdbc, alice, later, "QUEUED", now.minusSeconds(10));
        JobTestSupport.job(jdbc, alice, older, "QUEUED", now.minusSeconds(60));
        JobTestSupport.job(jdbc, alice, newer, "QUEUED", now.minusSeconds(1));
        JobTestSupport.job(jdbc, alice, future, "QUEUED", now.plus(Duration.ofHours(1)));

        assertThat(queue.claim("w").orElseThrow().clipId()).isEqualTo(older);
        assertThat(queue.claim("w").orElseThrow().clipId()).isEqualTo(later);
        assertThat(queue.claim("w").orElseThrow().clipId()).isEqualTo(newer);
        assertThat(queue.claim("w")).as("the future job is not due yet").isEmpty();
    }

    @Test
    void onlyAppEditJobsAreClaimedByTheApp() {
        UUID clip = JobTestSupport.clip(jdbc, alice, "UPLOADED");
        jdbc.sql("""
                INSERT INTO edit_jobs (owner_id, input_clip_id, type, runner, params, run_after)
                VALUES (:o, :c, 'SEPARATE', 'WORKER', '{"mode":"VOCALS_MUSIC"}'::jsonb, now() - interval '1 minute')
                """).param("o", alice).param("c", clip).update();

        assertThat(queue.claim("app")).isEmpty();
    }

    @Test
    void aJobWhoseClipIsNotQueuedIsCancelledNotRun() {
        UUID broken = JobTestSupport.clip(jdbc, alice, "UPLOADED");   // wrong: a queued job needs a QUEUED clip
        UUID good = JobTestSupport.clip(jdbc, alice, "QUEUED");
        long brokenJob = JobTestSupport.job(jdbc, alice, broken, "QUEUED", clock.instant().minusSeconds(60));
        JobTestSupport.job(jdbc, alice, good, "QUEUED", clock.instant().minusSeconds(1));

        var claimed = queue.claim("w").orElseThrow();

        assertThat(claimed.clipId()).isEqualTo(good);
        assertThat(jdbc.sql("SELECT state FROM edit_jobs WHERE id = :id").param("id", brokenJob)
                .query(String.class).single()).isEqualTo("CANCELLED");
        assertThat(clipState(broken)).isEqualTo("UPLOADED");
    }
}
