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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A merge from request to finished file, with the real FFmpeg, the real queue and storage. */
@Tag("ffmpeg")
@SpringBootTest
@Import(PostgresTestConfig.class)
class MergeJobFfmpegTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JobQueue queue;
    @Autowired
    MergeService merges;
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
        owner = JobTestSupport.user(jdbc, "merge@example.com");
    }

    /** A real finished clip: the fixture uploaded and converted by the real job, so it is a standard MP3 in storage. */
    private UUID finishedClip() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, owner, "UPLOADED");
        String key = "src/" + UUID.randomUUID();
        storage.put(key, FIXTURES.resolve("tone.mp3"), "application/octet-stream");
        jdbc.sql("UPDATE clips SET source_key = :k, source_duration_ms = 2000 WHERE id = :c").param("k", key).param("c", clip).update();
        queue.enqueue(owner, clip);
        runner.drain();
        await(clip, "DONE");
        // the job still deletes the source and clears its key just after DONE: wait for that to finish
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

    private String outputKey(UUID clip) {
        return jdbc.sql("SELECT output_key FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
    }

    @Test
    void threeClipsBecomeOneNewClipShorterByTheCrossfadesAndTheInputsSurvive() throws Exception {
        List<UUID> inputs = new ArrayList<>(List.of(finishedClip(), finishedClip(), finishedClip()));
        List<String> keysBefore = inputs.stream().map(this::outputKey).toList();
        long total = inputs.stream().mapToLong(this::durationOf).sum();

        UUID merged = merges.enqueue(owner, inputs, 500, null);
        runner.drain();
        await(merged, "DONE");

        Path downloaded = Files.createTempFile("merged", ".mp3");
        try (InputStream in = storage.open(outputKey(merged))) {
            Files.copy(in, downloaded, StandardCopyOption.REPLACE_EXISTING);
        }
        var info = probe.probe(downloaded);
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat((double) info.durationMs()).as("sum minus two crossfades").isBetween(total - 1000 - 120.0, total - 1000 + 120.0);
        assertThat(jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", merged).query(Long.class).single())
                .isEqualTo(Files.size(downloaded));
        for (int i = 0; i < inputs.size(); i++) {
            assertThat(outputKey(inputs.get(i))).isEqualTo(keysBefore.get(i));
            assertThat(storage.exists(keysBefore.get(i))).as("input " + i + " still in storage").isTrue();
            assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", inputs.get(i)).query(String.class).single()).isEqualTo("DONE");
        }
        Files.delete(downloaded);
    }

    @Test
    void withNoCrossfadeTheLengthsJustAdd() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();
        long total = durationOf(a) + durationOf(b);

        UUID merged = merges.enqueue(owner, List.of(a, b), 0, null);
        runner.drain();
        await(merged, "DONE");

        assertThat((double) durationOf(merged)).isBetween(total - 120.0, total + 120.0);
    }

    @Test
    void theOneCrossfadeInTheMiddleIsSmoothNotASilentGap() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();
        UUID merged = merges.enqueue(owner, List.of(a, b), 1000, null);
        runner.drain();
        await(merged, "DONE");

        Path file = Files.createTempFile("smooth", ".mp3");
        try (InputStream in = storage.open(outputKey(merged))) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        // The join is at about 1.0 s (2 s clip minus 1 s overlap) to 2.0 s; a gap would be silence, which volumedetect
        // would show as a very low mean level there.
        var r = new com.split.platform.ProcessExecutor().run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-ss", "1.2", "-t", "0.6",
                "-i", file.toString(), "-af", "volumedetect", "-f", "null", "-"), null, java.time.Duration.ofSeconds(30), 1 << 16);
        var m = java.util.regex.Pattern.compile("mean_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).isTrue();
        assertThat(Double.parseDouble(m.group(1))).as("level in the middle of the crossfade").isGreaterThan(-40);
        Files.delete(file);
    }

    @Test
    void aMissingInputFileFailsTheMergeAndFreesTheSpaceButTouchesNothingElse() throws Exception {
        UUID a = finishedClip();
        UUID b = finishedClip();
        UUID merged = merges.enqueue(owner, List.of(a, b), 500, null);
        storage.delete(outputKey(b));   // the file of the second input disappears before the job runs

        runner.drain();
        await(merged, "FAILED");

        var row = jdbc.sql("SELECT error_code || '/' || quota_bytes FROM clips WHERE id = :c").param("c", merged).query(String.class).single();
        assertThat(row).isEqualTo("SOURCE_MISSING/0");
        assertThat(storage.exists(outputKey(a))).isTrue();
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", a).query(String.class).single()).isEqualTo("DONE");
    }
}
