package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import({PostgresTestConfig.class, ControllableEngine.class})
class StuckJobRecoveryTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    StuckJobRecovery recovery;
    @Autowired
    WorkerIdentity worker;

    private long owner;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
        owner = JobTestSupport.user(jdbc, "stuck@example.com");
    }

    /** A job somebody claimed: PROCESSING, locked by {@code lockedBy} {@code minutesAgo} minutes ago. */
    private UUID processing(String lockedBy, int minutesAgo, int attempts) {
        UUID clip = JobTestSupport.clip(jdbc, owner, "PROCESSING");
        long job = JobTestSupport.job(jdbc, owner, clip, "PROCESSING", java.time.Instant.now());
        jdbc.sql("""
                UPDATE edit_jobs SET locked_by = :w, attempts = :a, started_at = now(),
                       locked_at = now() - make_interval(mins => :m) WHERE id = :id
                """).param("w", lockedBy).param("a", attempts).param("m", minutesAgo).param("id", job).update();
        return clip;
    }

    private String jobState(UUID clip) {
        return jdbc.sql("SELECT state FROM edit_jobs WHERE clip_id = :c").param("c", clip).query(String.class).single();
    }

    private String clipState(UUID clip) {
        return jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
    }

    @Test
    void afterARestartAJobLockedByAnOldBootGoesBackToTheQueue() {
        UUID lost = processing("old-host-1234abcd", 1, 1);

        assertThat(recovery.recoverAfterRestart()).isEqualTo("recovered=1");

        assertThat(jobState(lost)).isEqualTo("QUEUED");
        assertThat(clipState(lost)).isEqualTo("QUEUED");
        assertThat(jdbc.sql("SELECT locked_by FROM edit_jobs WHERE clip_id = :c").param("c", lost).query(String.class)
                .optional()).isEmpty();
    }

    @Test
    void afterARestartAJobOfThisBootIsLeftAlone() {
        UUID mine = processing(worker.id(), 1, 1);

        assertThat(recovery.recoverAfterRestart()).isEqualTo("recovered=0");

        assertThat(jobState(mine)).isEqualTo("PROCESSING");
    }

    @Test
    void aLostRunCountsAsAnAttemptSoTheLastOneEndsInFailure() {
        UUID lastChance = processing("old-host-1234abcd", 1, 3);

        recovery.recoverAfterRestart();

        assertThat(jobState(lastChance)).isEqualTo("FAILED");
        assertThat(clipState(lastChance)).isEqualTo("FAILED");
        assertThat(jdbc.sql("SELECT error_code, quota_bytes FROM clips WHERE id = :c").param("c", lastChance)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getLong(2)).single()).isEqualTo("JOB_LOST/0");
    }

    @Test
    void aJobThatKeepsKillingTheAppEndsFailedAfterThreeLosses() {
        UUID clip = processing("boot-1", 1, 1);
        for (int boot = 1; boot <= 3; boot++) {
            recovery.recoverAfterRestart();
            if (boot < 3) {
                assertThat(jobState(clip)).isEqualTo("QUEUED");
                // the next boot claims it again (attempt + 1) and dies
                jdbc.sql("UPDATE edit_jobs SET state='PROCESSING', attempts = attempts + 1, locked_by = :w, locked_at = now() "
                        + "WHERE clip_id = :c").param("w", "boot-" + (boot + 1)).param("c", clip).update();
                jdbc.sql("UPDATE clips SET state = 'PROCESSING' WHERE id = :c").param("c", clip).update();
            }
        }

        assertThat(jobState(clip)).isEqualTo("FAILED");
    }

    @Test
    void aJobOlderThanTheLimitIsRecoveredAndARecentOneIsNot() {
        UUID old = processing(worker.id(), 20, 1);
        UUID recent = processing("other-boot", 5, 1);

        assertThat(recovery.recoverStale()).isEqualTo("recovered=1");

        assertThat(jobState(old)).isEqualTo("QUEUED");
        assertThat(jobState(recent)).isEqualTo("PROCESSING");
    }

    @Test
    void aQueuedJobIsNeverTouched() {
        UUID clip = JobTestSupport.clip(jdbc, owner, "QUEUED");
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", java.time.Instant.now());

        assertThat(recovery.recoverStale()).isEqualTo("recovered=0");
        assertThat(recovery.recoverAfterRestart()).isEqualTo("recovered=0");
    }

    @Test
    void aRecoveredSecondEditKeepsTheEarlierResultWhenItFinallyFails() {
        UUID clip = JobTestSupport.clip(jdbc, owner, "PROCESSING");   // has output out/x from before
        jdbc.sql("UPDATE clips SET output_key = 'out/x', output_size_bytes = 100, output_duration_ms = 10000, "
                + "expires_at = now(), done_at = now() WHERE id = :c").param("c", clip).update();
        long job = JobTestSupport.job(jdbc, owner, clip, "PROCESSING", java.time.Instant.now());
        jdbc.sql("UPDATE edit_jobs SET locked_by='old-boot', attempts = 3, locked_at = now() WHERE id = :j")
                .param("j", job).update();

        recovery.recoverAfterRestart();

        assertThat(jobState(clip)).isEqualTo("FAILED");
        assertThat(clipState(clip)).isEqualTo("DONE");
    }
}
