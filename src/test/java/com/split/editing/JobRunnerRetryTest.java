package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.split.storage.StorageException;
import com.split.storage.StorageNotFoundException;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** What a failure does to a job: retry later, or end. The clock is the real one; "later" is moved with SQL. */
@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
class JobRunnerRetryTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobRunner runner;
    @Autowired
    JobQueue queue;
    @Autowired
    ControllableEngine.Engine engine;
    @MockitoSpyBean
    StorageService storage;

    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        JobRunnerTest.awaitTrue("idle", () -> runner.running() == 0);
        JobTestSupport.clean(jdbc);
        engine.reset();
        owner = JobTestSupport.user(jdbc, "retry@example.com");
    }

    private UUID queuedClip() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "QUEUED");
        Path file = Files.createTempFile("src", ".bin");
        Files.writeString(file, "source bytes");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, file, "audio/mpeg");
        Files.delete(file);
        jdbc.sql("UPDATE clips SET source_key = :k WHERE id = :c").param("k", key).param("c", clip).update();
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", Instant.now().minusSeconds(5));
        return clip;
    }

    private String jobState(UUID clip) {
        return jdbc.sql("SELECT state FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class).single();
    }

    private String clipState(UUID clip) {
        return jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
    }

    private int attempts(UUID clip) {
        return jdbc.sql("SELECT attempts FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(Integer.class).single();
    }

    /** Runs one attempt and waits until the job has been recorded (back in the queue, or finished). */
    private void attempt(UUID clip, int expectedAttempts) throws Exception {
        assertThat(runner.drain()).isEqualTo(1);
        JobRunnerTest.awaitTrue("attempt " + expectedAttempts + " recorded", () -> attempts(clip) == expectedAttempts
                && !"PROCESSING".equals(jobState(clip)));
    }

    private void makeDue(UUID clip) {
        jdbc.sql("UPDATE edit_jobs SET run_after = now() - interval '1 second' WHERE clip_id = :c").param("c", clip).update();
    }

    private long secondsUntilDue(UUID clip) {
        return jdbc.sql("SELECT extract(epoch FROM run_after - now())::bigint FROM edit_jobs WHERE clip_id = :c")
                .param("c", clip).query(Long.class).single();
    }

    @Test
    void aTransientFailureGoesBackToTheQueueDueLaterAndSucceedsOnTheNextTry() throws Exception {
        UUID clip = queuedClip();
        engine.failWith = new IllegalStateException("flaky");
        engine.failuresLeft.set(1);

        attempt(clip, 1);

        var row = jdbc.sql("SELECT state, locked_by, locked_at FROM edit_jobs WHERE clip_id = :c").param("c", clip)
                .query((rs, n) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getTimestamp(3)).single();
        assertThat(row).isEqualTo("QUEUED|null|null");
        assertThat(clipState(clip)).isEqualTo("QUEUED");
        assertThat(secondsUntilDue(clip)).as("first back-off is 30 s").isBetween(25L, 31L);
        assertThat(runner.drain()).as("not due yet: nobody takes it").isZero();

        makeDue(clip);
        attempt(clip, 2);
        JobRunnerTest.awaitTrue("DONE", () -> "DONE".equals(clipState(clip)));
        assertThat(jobState(clip)).isEqualTo("DONE");
        assertThat(attempts(clip)).isEqualTo(2);
    }

    @Test
    void afterTheLastAttemptTheJobFailsAndTheSpaceIsFree() throws Exception {
        UUID clip = queuedClip();
        engine.failWith = new IllegalStateException("always");

        for (int n = 1; n <= 3; n++) {
            attempt(clip, n);
            if (n < 3) {
                assertThat(jobState(clip)).isEqualTo("QUEUED");
                makeDue(clip);
            }
        }

        assertThat(jobState(clip)).isEqualTo("FAILED");
        var row = jdbc.sql("SELECT state, error_code, quota_bytes FROM clips WHERE id = :c").param("c", clip)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getString(2) + "/" + rs.getLong(3)).single();
        assertThat(row).isEqualTo("FAILED/JOB_ERROR/0");
        assertThat(engine.calls.get()).isEqualTo(3);
    }

    @Test
    void theDelaysGrowThirtySecondsTwoMinutesTenMinutes() throws Exception {
        UUID clip = queuedClip();
        jdbc.sql("UPDATE edit_jobs SET max_attempts = 4 WHERE clip_id = :c").param("c", clip).update();
        engine.failWith = new IllegalStateException("always");

        attempt(clip, 1);
        assertThat(secondsUntilDue(clip)).isBetween(25L, 31L);
        makeDue(clip);
        attempt(clip, 2);
        assertThat(secondsUntilDue(clip)).isBetween(115L, 121L);
        makeDue(clip);
        attempt(clip, 3);
        assertThat(secondsUntilDue(clip)).isBetween(595L, 601L);
    }

    @Test
    void aPermanentFailureEndsAtOnceWithoutRetry() throws Exception {
        UUID clip = queuedClip();
        engine.failWith = new EngineException("EDIT_FAILED", "damaged file");

        attempt(clip, 1);

        assertThat(jobState(clip)).isEqualTo("FAILED");
        assertThat(engine.calls.get()).isEqualTo(1);
    }

    @Test
    void aTimeoutIsRetriedOnceThenEnds() throws Exception {
        UUID clip = queuedClip();
        engine.failWith = new EngineException("EDIT_TIMEOUT", "too slow");

        attempt(clip, 1);
        assertThat(jobState(clip)).as("one more try").isEqualTo("QUEUED");
        makeDue(clip);
        attempt(clip, 2);

        assertThat(jobState(clip)).isEqualTo("FAILED");
        assertThat(clipState(clip)).isEqualTo("FAILED");
    }

    @Test
    void aStorageProblemIsRetried() throws Exception {
        UUID clip = queuedClip();
        doThrow(new StorageException("bucket unreachable", null)).when(storage).open(anyString());

        attempt(clip, 1);

        assertThat(jobState(clip)).isEqualTo("QUEUED");
        assertThat(jdbc.sql("SELECT error FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("Storage failed");
    }

    @Test
    void aSourceMissingFromStorageIsFinal() throws Exception {
        UUID clip = queuedClip();
        doThrow(new StorageNotFoundException("gone")).when(storage).open(anyString());

        attempt(clip, 1);

        assertThat(jobState(clip)).isEqualTo("FAILED");
        assertThat(jdbc.sql("SELECT error_code FROM clips WHERE id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("SOURCE_MISSING");
    }

    @Test
    void aStaleRunCannotRescheduleAJobSomeoneElseOwns() throws Exception {
        UUID clip = queuedClip();
        engine.holdNext();
        engine.failWith = new IllegalStateException("late failure");
        runner.drain();
        assertThat(engine.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        jdbc.sql("UPDATE edit_jobs SET locked_by = 'someone-else', attempts = attempts + 1 WHERE clip_id = :c")
                .param("c", clip).update();

        engine.release.countDown();
        JobRunnerTest.awaitTrue("run finished", () -> runner.running() == 0);

        assertThat(jobState(clip)).isEqualTo("PROCESSING");
        assertThat(jdbc.sql("SELECT locked_by FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("someone-else");
        assertThat(clipState(clip)).isEqualTo("PROCESSING");
    }

    @Test
    void aSecondEditThatKeepsFailingFinallyBringsBackTheEarlierResult() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "DONE");   // result out/x, which must really exist
        Path result = Files.createTempFile("res", ".bin");
        Files.writeString(result, "earlier result");
        storage.put("out/x", result, "audio/mpeg");
        Files.delete(result);
        queue.enqueue(owner, clip, List.of(new Trim(1000, 4000)));
        engine.failWith = new IllegalStateException("always");

        attempt(clip, 1);
        assertThat(clipState(clip)).as("still waiting for the retry").isEqualTo("QUEUED");
        assertThat(jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo("out/x");
        makeDue(clip);
        attempt(clip, 2);
        makeDue(clip);
        attempt(clip, 3);

        assertThat(clipState(clip)).isEqualTo("DONE");
        assertThat(jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo("out/x");
    }

    @Test
    void whenTheSourceCannotBeDeletedAfterSuccessItsKeyStaysAsTheMarkerForTheSweep() throws Exception {
        UUID clip = queuedClip();
        String key = jdbc.sql("SELECT source_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
        doThrow(new StorageException("cannot delete", null)).when(storage).delete(key);

        attempt(clip, 1);
        JobRunnerTest.awaitTrue("DONE", () -> "DONE".equals(clipState(clip)));

        assertThat(jdbc.sql("SELECT source_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo(key);
        assertThat(storage.exists(key)).isTrue();
    }
}
