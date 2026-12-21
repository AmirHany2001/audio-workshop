package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.media.MediaProbe;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import com.split.platform.ProcessExecutor;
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

/** A mix from request to finished file with the real FFmpeg. */
@Tag("ffmpeg")
@SpringBootTest
@Import(PostgresTestConfig.class)
class MixJobFfmpegTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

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
        owner = JobTestSupport.user(jdbc, "mix@example.com");
    }

    private UUID finishedClip() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, FIXTURES.resolve("tone.mp3"), "application/octet-stream");
        jdbc.sql("UPDATE clips SET source_key = :k, source_duration_ms = 2000 WHERE id = :c").param("k", key).param("c", clip).update();
        queue.enqueue(owner, clip);
        runner.drain();
        await(clip, "DONE");
        JobRunnerTest.awaitTrue("source key cleared", () -> jdbc.sql("SELECT source_key IS NULL FROM clips WHERE id = :c")
                .param("c", clip).query(Boolean.class).single());
        return clip;
    }

    private void await(UUID clip, String state) throws Exception {
        JobRunnerTest.awaitTrue("clip " + state, () -> state.equals(
                jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single()));
    }

    private int durationOf(UUID clip) {
        return jdbc.sql("SELECT output_duration_ms FROM clips WHERE id = :c").param("c", clip).query(Integer.class).single();
    }

    private Path download(UUID clip) throws Exception {
        String key = jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
        Path file = Files.createTempFile("mixed", ".mp3");
        try (InputStream in = storage.open(key)) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }

    private UUID run(MixRequest.Input... inputs) throws Exception {
        UUID mixed = mixes.enqueue(owner, List.of(inputs), null);
        runner.drain();
        await(mixed, "DONE");
        return mixed;
    }

    /** Mean level in dB of a stretch of the file. */
    private double meanDb(Path file, String from, String length) throws Exception {
        var r = new ProcessExecutor().run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-ss", from, "-t", length,
                "-i", file.toString(), "-af", "volumedetect", "-f", "null", "-"), null, Duration.ofSeconds(30), 1 << 16);
        var m = Pattern.compile("mean_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).as(r.stderrTail()).isTrue();
        return Double.parseDouble(m.group(1));
    }

    @Test
    void theResultIsAsLongAsTheLatestEndAndTheInputsAreUntouched() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();
        String keyA = jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", a).query(String.class).single();
        long expected = Math.max(durationOf(a), 1500L + durationOf(b));

        UUID mixed = run(new MixRequest.Input(a, null, 1.0, 0), new MixRequest.Input(b, null, 1.0, 1500));

        Path file = download(mixed);
        var info = probe.probe(file);
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat((double) info.durationMs()).isBetween(expected - 120.0, expected + 120.0);
        assertThat(storage.exists(keyA)).isTrue();
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", a).query(String.class).single()).isEqualTo("DONE");
        Files.delete(file);
    }

    @Test
    void theGainMovesTheLevelAndTheStartLeavesSilenceBefore() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();

        Path loud = download(run(new MixRequest.Input(a, null, 1.0, 0), new MixRequest.Input(b, null, 0.0, 0)));
        Path quiet = download(run(new MixRequest.Input(a, null, 0.25, 0), new MixRequest.Input(b, null, 0.0, 0)));
        // 0.25 is -12 dB
        assertThat(meanDb(loud, "0.2", "1.0") - meanDb(quiet, "0.2", "1.0")).isBetween(10.0, 14.0);

        Path late = download(run(new MixRequest.Input(a, null, 0.0, 0), new MixRequest.Input(b, null, 1.0, 1500)));
        assertThat(meanDb(late, "0.1", "1.0")).as("before the start").isLessThan(-60);
        assertThat(meanDb(late, "1.7", "0.6")).as("after the start").isGreaterThan(-40);
        for (Path p : List.of(loud, quiet, late)) {
            Files.delete(p);
        }
    }

    @Test
    void twoHundredPercentOnEveryInputDoesNotClip() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();
        UUID c = finishedClip();

        Path file = download(run(new MixRequest.Input(a, null, 2.0, 0), new MixRequest.Input(b, null, 2.0, 0), new MixRequest.Input(c, null, 2.0, 0)));

        var r = new ProcessExecutor().run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-i", file.toString(), "-af", "volumedetect",
                "-f", "null", "-"), null, Duration.ofSeconds(30), 1 << 16);
        var m = Pattern.compile("max_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).isTrue();
        // the encoder may add a little over the limiter's 0.95 (about -0.45 dB), but never reach a hard clip
        assertThat(Double.parseDouble(m.group(1))).isLessThan(0.5);
        Files.delete(file);
    }
}
