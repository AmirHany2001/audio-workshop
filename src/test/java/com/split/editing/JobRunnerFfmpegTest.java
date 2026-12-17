package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.media.MediaProbe;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The whole path with the REAL engine: queue, runner, FFmpeg, storage, database. The fake engine is not imported. */
@Tag("ffmpeg")
@SpringBootTest
@Import(PostgresTestConfig.class)
class JobRunnerFfmpegTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    JobRunner runner;
    @Autowired
    StorageService storage;
    @Autowired
    MediaProbe probe;

    @BeforeEach
    void setUp() {
        FfmpegSupport.requireFfmpeg();
        JobTestSupport.clean(jdbc);
    }

    private UUID uploadedClip(long owner, String fixture) throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, FIXTURES.resolve(fixture), "application/octet-stream");
        jdbc.sql("UPDATE clips SET source_key = :k, source_duration_ms = 2000 WHERE id = :c")
                .param("k", key).param("c", clip).update();
        return clip;
    }

    private void awaitClip(UUID clip, String state) throws Exception {
        JobRunnerTest.awaitTrue("clip " + state, () -> state.equals(
                jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single()));
    }

    @Test
    void anMp4BecomesADownloadableMp3AndTheSourceIsGone() throws Exception {
        long owner = JobTestSupport.user(jdbc, "ffmpeg@example.com");
        UUID clip = uploadedClip(owner, "video-with-audio.mp4");
        String sourceKey = jdbc.sql("SELECT source_key FROM clips WHERE id = :c").param("c", clip)
                .query(String.class).single();

        queue.enqueue(owner, clip);
        runner.drain();
        awaitClip(clip, "DONE");

        String outputKey = jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip)
                .query(String.class).single();
        Path downloaded = Files.createTempFile("out", ".mp3");
        try (InputStream in = storage.open(outputKey)) {
            Files.copy(in, downloaded, StandardCopyOption.REPLACE_EXISTING);
        }
        var info = probe.probe(downloaded);
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", clip).query(Long.class)
                .single()).isEqualTo(Files.size(downloaded));
        JobRunnerTest.awaitTrue("source removed", () -> !storage.exists(sourceKey));
        Files.delete(downloaded);
    }

    @Test
    void aCorruptFileEndsFailedWithTheSpaceFreed() throws Exception {
        long owner = JobTestSupport.user(jdbc, "corrupt@example.com");
        UUID clip = uploadedClip(owner, "corrupt.mp3");

        queue.enqueue(owner, clip);
        runner.drain();
        awaitClip(clip, "FAILED");

        var row = jdbc.sql("SELECT error_code, quota_bytes FROM clips WHERE id = :c").param("c", clip)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getLong(2)).single();
        assertThat(row).isEqualTo("EDIT_FAILED/0");
    }

    @Test
    void aResultOverTheSizeLimitIsRefused() throws Exception {
        long owner = JobTestSupport.user(jdbc, "big@example.com");
        UUID clip = uploadedClip(owner, "tone.mp3");
        jdbc.sql("UPDATE app_settings SET value = '100' WHERE key = 'max_output_bytes'").update();
        try {
            queue.enqueue(owner, clip);
            runner.drain();
            awaitClip(clip, "FAILED");
        } finally {
            jdbc.sql("UPDATE app_settings SET value = '31457280' WHERE key = 'max_output_bytes'").update();
        }

        assertThat(jdbc.sql("SELECT error_code FROM clips WHERE id = :c").param("c", clip).query(String.class)
                .single()).isEqualTo("OUTPUT_TOO_LARGE");
        assertThat(Instant.now()).isNotNull();
    }

    @Test
    void theNewOperationsGoThroughTheQueueTheRealEngineAndEndAsAnMp3OfTheRightLength() throws Exception {
        long owner = JobTestSupport.user(jdbc, "effects@example.com");
        UUID clip = uploadedClip(owner, "tone.mp3");   // 2 s

        queue.enqueue(owner, clip, java.util.List.of(new Normalize(), new Fade(200, 200), new Speed(2.0), new Volume(-3)));
        runner.drain();
        awaitClip(clip, "DONE");

        var row = jdbc.sql("SELECT output_key, output_duration_ms FROM clips WHERE id = :c").param("c", clip)
                .query((rs, n) -> new Object[] {rs.getString(1), rs.getInt(2)}).single();
        Path downloaded = Files.createTempFile("fx", ".mp3");
        try (InputStream in = storage.open((String) row[0])) {
            Files.copy(in, downloaded, StandardCopyOption.REPLACE_EXISTING);
        }
        var info = probe.probe(downloaded);
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat((double) info.durationMs()).as("2 s at double speed").isBetween(800.0, 1200.0);
        assertThat((int) row[1]).isEqualTo((int) info.durationMs());
    }
}
