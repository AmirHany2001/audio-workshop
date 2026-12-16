package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.support.PostgresTestConfig;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The database itself refuses wrong rows, whatever code writes them (V6). */
@SpringBootTest
@Import(PostgresTestConfig.class)
class EditJobSchemaTest {

    @Autowired
    JdbcClient jdbc;

    private long owner;
    private UUID clip;

    @BeforeEach
    void setUp() {
        JobTestSupport.clean(jdbc);
        owner = JobTestSupport.user(jdbc, "a@example.com");
        clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
    }

    @Test
    void aNewJobGetsItsDefaults() {
        long id = JobTestSupport.job(jdbc, owner, clip, "QUEUED", Instant.now());

        var row = jdbc.sql("SELECT type, runner, attempts, max_attempts FROM edit_jobs WHERE id = :id").param("id", id)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getString(2) + "/" + rs.getInt(3) + "/" + rs.getInt(4))
                .single();
        assertThat(row).isEqualTo("EDIT/APP/0/3");
    }

    @Test
    void anEditJobNeedsAClipAndNoInputClip() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO edit_jobs (owner_id, type) VALUES (:o, 'EDIT')")
                .param("o", owner).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, input_clip_id) VALUES (:o, :c, :c)")
                .param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aSeparationJobMustRunOnTheWorkerWithAMode() {
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO edit_jobs (owner_id, input_clip_id, type, runner, params)
                VALUES (:o, :c, 'SEPARATE', 'APP', '{"mode":"VOCALS_MUSIC"}'::jsonb)
                """).param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO edit_jobs (owner_id, input_clip_id, type, runner, params)
                VALUES (:o, :c, 'SEPARATE', 'WORKER', '{"mode":"NOPE"}'::jsonb)
                """).param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.sql("""
                INSERT INTO edit_jobs (owner_id, input_clip_id, type, runner, params)
                VALUES (:o, :c, 'SEPARATE', 'WORKER', '{"mode":"FULL_SPLIT"}'::jsonb)
                """).param("o", owner).param("c", clip).update();
    }

    @Test
    void valuesOutsideTheAllowedListsAreRefused() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, state) VALUES (:o, :c, 'WAITING')")
                .param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, attempts) VALUES (:o, :c, -1)")
                .param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, max_attempts) VALUES (:o, :c, 0)")
                .param("o", owner).param("c", clip).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aClipHasAtMostOneActiveJobButFinishedOnesDoNotCount() {
        JobTestSupport.job(jdbc, owner, clip, "DONE", Instant.now());
        JobTestSupport.job(jdbc, owner, clip, "FAILED", Instant.now());
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", Instant.now());

        assertThatThrownBy(() -> JobTestSupport.job(jdbc, owner, clip, "PROCESSING", Instant.now()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingTheClipDeletesItsJobs() {
        JobTestSupport.job(jdbc, owner, clip, "QUEUED", Instant.now());

        jdbc.sql("DELETE FROM clips WHERE id = :id").param("id", clip).update();

        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single()).isZero();
    }
}
