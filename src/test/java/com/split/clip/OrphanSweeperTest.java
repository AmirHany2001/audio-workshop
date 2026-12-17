package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest
@Import(PostgresTestConfig.class)
class OrphanSweeperTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    OrphanSweeper sweeper;
    @MockitoSpyBean
    StorageService storage;

    private long owner;

    @BeforeEach
    void setUp() {
        reset(storage);
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        owner = jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('sweep@example.com','x',now()) RETURNING id")
                .query(Long.class).single();
    }

    private String put(String key) throws Exception {
        Path f = Files.createTempFile("sw", ".bin");
        Files.writeString(f, "bytes");
        storage.put(key, f, "audio/mpeg");
        Files.delete(f);
        return key;
    }

    /** A clip in {@code state}, created {@code hoursAgo} hours ago, with a stored source object. */
    private UUID clip(String state, int hoursAgo, boolean withOutput) throws Exception {
        UUID id = UUID.randomUUID();
        String source = put("src/" + id);
        String out = withOutput ? put("out/" + id) : null;
        boolean done = withOutput;
        jdbc.sql("""
                INSERT INTO clips (id, owner_id, state, title, original_filename, quota_bytes, source_key, source_duration_ms,
                                   output_key, output_size_bytes, output_duration_ms, expires_at, done_at, created_at)
                VALUES (:id, :o, :s, 't', 'f.mp3', 100, :src, 10000, :out, :size, :dur,
                        CASE WHEN :done THEN now() END, CASE WHEN :done THEN now() END,
                        now() - make_interval(hours => :h))
                """).param("id", id).param("o", owner).param("s", state).param("src", source)
                .param("out", out, java.sql.Types.VARCHAR).param("size", done ? 100L : null, java.sql.Types.BIGINT)
                .param("dur", done ? 10000 : null, java.sql.Types.INTEGER).param("done", done).param("h", hoursAgo).update();
        return id;
    }

    private boolean exists(UUID id) {
        return jdbc.sql("SELECT count(*) FROM clips WHERE id = :id").param("id", id).query(Integer.class).single() == 1;
    }

    @Test
    void anUnfinishedUploadIsRemovedAfterTwoHoursNotBefore() throws Exception {
        UUID old = clip("PENDING_UPLOAD", 3, false);
        UUID recent = clip("PENDING_UPLOAD", 1, false);

        sweeper.sweep();

        assertThat(exists(old)).isFalse();
        assertThat(storage.exists("src/" + old)).as("its file is gone too").isFalse();
        assertThat(exists(recent)).isTrue();
        assertThat(storage.exists("src/" + recent)).isTrue();
    }

    @Test
    void anUploadedClipNobodyEditedIsRemovedAfterADay() throws Exception {
        UUID old = clip("UPLOADED", 25, false);
        UUID recent = clip("UPLOADED", 23, false);

        sweeper.sweep();

        assertThat(exists(old)).isFalse();
        assertThat(storage.exists("src/" + old)).isFalse();
        assertThat(exists(recent)).isTrue();
    }

    @Test
    void aFailedClipIsRemovedAfterAWeekMeasuredFromItsLastJob() throws Exception {
        UUID old = clip("FAILED", 24 * 8, false);
        UUID retriedRecently = clip("FAILED", 24 * 8, false);
        long ownerId = owner;
        long job = jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, state, finished_at) VALUES (:o, :c, 'FAILED', now()) RETURNING id")
                .param("o", ownerId).param("c", retriedRecently).query(Long.class).single();
        assertThat(job).isPositive();

        sweeper.sweep();

        assertThat(exists(old)).isFalse();
        assertThat(exists(retriedRecently)).as("its last job ended just now").isTrue();
    }

    @Test
    void aDoneClipIsNeverRemovedByAge() throws Exception {
        UUID done = clip("DONE", 24 * 30, true);
        jdbc.sql("UPDATE clips SET source_key = NULL WHERE id = :id").param("id", done).update();

        sweeper.sweep();

        assertThat(exists(done)).isTrue();
        assertThat(storage.exists("out/" + done)).isTrue();
    }

    @Test
    void aDeleteThatWasCutShortIsFinished() throws Exception {
        UUID id = clip("DELETED", 0, true);

        sweeper.sweep();

        assertThat(exists(id)).isFalse();
        assertThat(storage.exists("src/" + id)).isFalse();
        assertThat(storage.exists("out/" + id)).isFalse();
    }

    @Test
    void whenDeletingAFileFailsTheRowStaysAndTheNextRunFinishes() throws Exception {
        UUID id = clip("DELETED", 0, false);
        doThrow(new com.split.storage.StorageException("down", null)).when(storage).delete(anyString());

        sweeper.sweep();
        assertThat(exists(id)).as("row kept so the sweep can try again").isTrue();

        reset(storage);
        sweeper.sweep();
        assertThat(exists(id)).isFalse();
        assertThat(storage.exists("src/" + id)).isFalse();
    }

    @Test
    void aLeftoverSourceOfADoneClipIsDeletedAndItsKeyCleared() throws Exception {
        UUID id = clip("DONE", 1, true);

        sweeper.sweep();

        assertThat(exists(id)).isTrue();
        assertThat(jdbc.sql("SELECT source_key FROM clips WHERE id = :id").param("id", id).query(String.class).optional())
                .isEmpty();
        assertThat(storage.exists("src/" + id)).isFalse();
        assertThat(storage.exists("out/" + id)).as("the result stays").isTrue();
    }

    @Test
    void aClipThatWasQueuedForAnEditInTheMeantimeIsNotRemoved() throws Exception {
        UUID id = clip("UPLOADED", 30, false);
        // the user's edit wins the race: the state changes before the sweep's guarded UPDATE
        jdbc.sql("UPDATE clips SET state = 'QUEUED' WHERE id = :id").param("id", id).update();

        sweeper.sweep();

        assertThat(exists(id)).isTrue();
        assertThat(storage.exists("src/" + id)).isTrue();
    }

    @Test
    void sweepingTwiceInARowIsHarmless() throws Exception {
        UUID id = clip("PENDING_UPLOAD", 5, false);

        sweeper.sweep();
        assertThat(sweeper.sweep()).isEqualTo("pending=0 uploaded=0 failed=0 deleted=0 sources=0");
        assertThat(exists(id)).isFalse();
    }
}
