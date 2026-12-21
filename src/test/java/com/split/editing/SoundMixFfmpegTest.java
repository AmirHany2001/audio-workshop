package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.media.MediaProbe;
import com.split.platform.ProcessExecutor;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A clap-style sound laid over a real clip, with the real library files and the real FFmpeg. */
@Tag("ffmpeg")
@SpringBootTest
@Import(PostgresTestConfig.class)
class SoundMixFfmpegTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    MixService mixes;
    @Autowired
    JobRunner runner;
    @Autowired
    StorageService storage;
    @Autowired
    MediaProbe probe;

    private long owner;

    @BeforeEach
    void setUp() {
        FfmpegSupport.requireFfmpeg();
        JobTestSupport.clean(jdbc);
        jdbc.sql("UPDATE sound_effects SET active = TRUE").update();
        owner = JobTestSupport.user(jdbc, "sfx@example.com");
    }

    @Test
    void theSoundPlaysAtItsStartAndTheClipKeepsItsLength() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, Paths.get("src/test/resources/fixtures/audio/tone.mp3"), "application/octet-stream");
        jdbc.sql("UPDATE clips SET source_key = :k, source_duration_ms = 2000 WHERE id = :c").param("k", key).param("c", clip).update();
        queue.enqueue(owner, clip);
        runner.drain();
        JobRunnerTest.awaitTrue("clip DONE", () -> "DONE".equals(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single()));
        JobRunnerTest.awaitTrue("source key cleared", () -> jdbc.sql("SELECT source_key IS NULL FROM clips WHERE id = :c").param("c", clip).query(Boolean.class).single());
        int clipMs = jdbc.sql("SELECT output_duration_ms FROM clips WHERE id = :c").param("c", clip).query(Integer.class).single();
        UUID sound = jdbc.sql("SELECT id FROM sound_effects WHERE slug = 'bell'").query(UUID.class).single();

        // the clip is silent from the point of view of this check only if we mute it: gain 0, so only the bell is heard
        UUID mixed = mixes.enqueue(owner, List.of(new MixRequest.Input(clip, null, 0.0, 0), new MixRequest.Input(null, sound, 1.0, 1000)), null);
        runner.drain();
        JobRunnerTest.awaitTrue("mix DONE", () -> "DONE".equals(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", mixed).query(String.class).single()));

        String outKey = jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", mixed).query(String.class).single();
        Path file = Files.createTempFile("sfxmix", ".mp3");
        try (InputStream in = storage.open(outKey)) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        int bellMs = jdbc.sql("SELECT duration_ms FROM sound_effects WHERE slug = 'bell'").query(Integer.class).single();
        assertThat((double) probe.probe(file).durationMs()).isBetween(Math.max(clipMs, 1000 + bellMs) - 120.0, Math.max(clipMs, 1000 + bellMs) + 120.0);
        assertThat(meanDb(file, "0.0", "0.8")).as("before the bell").isLessThan(-60);
        assertThat(meanDb(file, "1.05", "0.3")).as("while the bell rings").isGreaterThan(-50);
        Files.delete(file);
    }

    private static double meanDb(Path file, String from, String length) throws Exception {
        var r = new ProcessExecutor().run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-ss", from, "-t", length, "-i",
                file.toString(), "-af", "volumedetect", "-f", "null", "-"), null, Duration.ofSeconds(30), 1 << 16);
        var m = Pattern.compile("mean_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).as(r.stderrTail()).isTrue();
        return Double.parseDouble(m.group(1));
    }
}
