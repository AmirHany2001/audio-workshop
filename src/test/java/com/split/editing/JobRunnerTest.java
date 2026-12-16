package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;

import com.split.platform.ErrorCode;
import com.split.support.PostgresTestConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.split.storage.StorageService;

/** The whole run of a job with a fake engine: real PostgreSQL, real (local) storage, real threads. */
@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
class JobRunnerTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobRunner runner;
    @Autowired
    ControllableEngine.Engine engine;
    @Autowired
    DataSource dataSource;
    @MockitoSpyBean
    StorageService storage;
    @Value("${app.upload.work-dir}")
    String workDir;

    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        awaitTrue("previous job finished", () -> runner.running() == 0);
        JobTestSupport.clean(jdbc);
        engine.reset();
        owner = JobTestSupport.user(jdbc, "runner@example.com");
    }

    /** A QUEUED clip whose source really exists in storage, plus its waiting job. */
    private UUID queuedClipWithSource() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "QUEUED");
        Path file = Files.createTempFile("src", ".bin");
        Files.writeString(file, "source bytes");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, file, "audio/mpeg");
        Files.delete(file);
        jdbc.sql("UPDATE clips SET source_key = :k WHERE id = :c").param("k", key).param("c", clip).update();
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", java.time.Instant.now().minusSeconds(5));
        return clip;
    }

    private String jobState(UUID clip) {
        return jdbc.sql("SELECT state FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class).single();
    }

    private String clipState(UUID clip) {
        return jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
    }

    static void awaitTrue(String what, BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (System.nanoTime() < end) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("timed out waiting for: " + what);
    }

    private long jobDirs() {
        File[] dirs = new File(workDir).listFiles((d, n) -> n.startsWith("job-"));
        return dirs == null ? 0 : dirs.length;
    }

    @Test
    void aJobRunsFromQueuedToDone() throws Exception {
        UUID clip = queuedClipWithSource();
        String sourceKey = jdbc.sql("SELECT source_key FROM clips WHERE id = :c").param("c", clip)
                .query(String.class).single();

        assertThat(runner.drain()).isEqualTo(1);
        awaitTrue("job DONE", () -> "DONE".equals(jobState(clip)));

        var row = jdbc.sql("""
                SELECT state, output_key, output_size_bytes, output_duration_ms, quota_bytes, source_key,
                       expires_at = done_at + interval '30 days' AS expiry_ok
                FROM clips WHERE id = :c
                """).param("c", clip).query((rs, n) -> new Object[] {rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getInt(4), rs.getLong(5), rs.getString(6), rs.getBoolean(7)}).single();
        assertThat(row[0]).isEqualTo("DONE");
        assertThat((String) row[1]).startsWith("out/");
        assertThat(row[2]).isEqualTo((long) "fake audio result".length());
        assertThat(row[3]).isEqualTo(1234);
        assertThat(row[4]).as("quota becomes the real size").isEqualTo((long) "fake audio result".length());
        assertThat(row[5]).as("the source is not kept").isNull();
        assertThat(row[6]).as("expires after the retention days").isEqualTo(true);
        assertThat(storage.exists((String) row[1])).isTrue();
        awaitTrue("source deleted", () -> !storage.exists(sourceKey));
        awaitTrue("work folder removed", () -> jobDirs() == 0);
    }

    @Test
    void noDatabaseConnectionIsHeldWhileTheEngineRuns() throws Exception {
        UUID clip = queuedClipWithSource();
        engine.holdNext();

        runner.drain();
        assertThat(engine.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        Thread.sleep(300);   // let any wrongly held connection show up

        var pool = ((HikariDataSource) dataSource).getHikariPoolMXBean();
        assertThat(pool.getActiveConnections()).as("connections in use while the engine works").isZero();
        assertThat(jobState(clip)).isEqualTo("PROCESSING");

        engine.release.countDown();
        awaitTrue("job DONE", () -> "DONE".equals(jobState(clip)));
    }

    @Test
    void aStaleRunCannotOverwriteAJobSomeoneElseOwns() throws Exception {
        UUID clip = queuedClipWithSource();
        engine.holdNext();
        runner.drain();
        assertThat(engine.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        // recovery gave the job to another worker while this run was still busy
        jdbc.sql("UPDATE edit_jobs SET locked_by = 'someone-else', attempts = attempts + 1 WHERE clip_id = :c")
                .param("c", clip).update();
        engine.release.countDown();
        awaitTrue("run finished", () -> runner.running() == 0);

        assertThat(jobState(clip)).as("the new owner's job is untouched").isEqualTo("PROCESSING");
        assertThat(clipState(clip)).isEqualTo("PROCESSING");
        verify(storage).delete(startsWith("out/"));   // the result that nobody wants was removed again
        assertThat(jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip).query(String.class)
                .optional()).isEmpty();
        awaitTrue("work folder removed", () -> jobDirs() == 0);
    }

    @Test
    void onlyAsManyJobsRunAsThereArePermits() throws Exception {
        UUID first = queuedClipWithSource();
        UUID second = queuedClipWithSource();
        engine.holdNext();

        assertThat(runner.drain()).isEqualTo(1);
        assertThat(engine.entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(runner.drain()).as("no free permit: nothing is claimed").isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs WHERE state = 'QUEUED'").query(Long.class).single())
                .as("the other job waits in the database").isEqualTo(1);

        engine.release.countDown();
        awaitTrue("first finished", () -> runner.running() == 0);
        assertThat(runner.drain()).isEqualTo(1);
        awaitTrue("both DONE", () -> "DONE".equals(jobState(first)) && "DONE".equals(jobState(second)));
    }

    @Test
    void anEngineFailureEndsTheJobAndFreesTheSpace() throws Exception {
        UUID clip = queuedClipWithSource();
        engine.failWith = new EngineException("BAD_INPUT", "cannot decode this");

        runner.drain();
        awaitTrue("job FAILED", () -> "FAILED".equals(jobState(clip)));

        var row = jdbc.sql("SELECT state, error_code, quota_bytes FROM clips WHERE id = :c").param("c", clip)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getString(2) + "/" + rs.getLong(3)).single();
        assertThat(row).isEqualTo("FAILED/BAD_INPUT/0");
        assertThat(jdbc.sql("SELECT error FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("cannot decode this");
        awaitTrue("work folder removed", () -> jobDirs() == 0);
    }

    @Test
    void anUnexpectedExceptionAlsoEndsTheJobInsteadOfLeavingItStuck() throws Exception {
        UUID clip = queuedClipWithSource();
        engine.failWith = new IllegalStateException("boom");

        runner.drain();
        awaitTrue("job FAILED", () -> "FAILED".equals(jobState(clip)));

        assertThat(jdbc.sql("SELECT error_code FROM clips WHERE id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("JOB_ERROR");
        assertThat(runner.running()).isLessThanOrEqualTo(1);
    }

    @Test
    void aClipWithoutASourceFailsClearly() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "QUEUED");
        jdbc.sql("UPDATE clips SET source_key = NULL WHERE id = :c").param("c", clip).update();
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", java.time.Instant.now().minusSeconds(5));

        runner.drain();
        awaitTrue("job FAILED", () -> "FAILED".equals(jobState(clip)));

        assertThat(jdbc.sql("SELECT error_code FROM clips WHERE id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("SOURCE_MISSING");
    }

    @Test
    void theJobIdIsInTheLogContextWhileItRuns() throws Exception {
        UUID clip = queuedClipWithSource();
        long jobId = jdbc.sql("SELECT id FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(Long.class).single();

        runner.drain();
        awaitTrue("job DONE", () -> "DONE".equals(jobState(clip)));

        assertThat(engine.jobIdSeenInMdc.get()).isEqualTo(String.valueOf(jobId));
    }

    @Test
    void theWorkerNameFitsTheColumn() {
        assertThat(new WorkerIdentity().id().length()).isLessThanOrEqualTo(60);
        assertThat(new WorkerIdentity().id()).isNotEqualTo(new WorkerIdentity().id());
    }

    @Test
    void theErrorCodeEnumIsStillAnErrorCode() {
        assertThat(ErrorCode.class.isAssignableFrom(EditingErrorCode.class)).isTrue();
    }
}
