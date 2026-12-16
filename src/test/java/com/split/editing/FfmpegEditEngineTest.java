package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.split.media.FfprobeMediaProbe;
import com.split.media.MediaInfo;
import com.split.platform.ProcessExecutor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** The real FFmpeg on tiny fixtures. Checks the result with ffprobe, not with our own code. */
@Tag("ffmpeg")
class FfmpegEditEngineTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    private final ProcessExecutor executor = new ProcessExecutor();
    private FfprobeMediaProbe probe;
    private FfmpegEditEngine engine;

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() {
        FfmpegSupport.requireFfmpeg();
        probe = new FfprobeMediaProbe(executor, JsonMapper.builder().build(), "ffprobe", 20);
        engine = new FfmpegEditEngine(executor, probe, "ffmpeg", 60);
    }

    private Path copy(String name) throws Exception {
        Path p = dir.resolve("source");
        Files.copy(FIXTURES.resolve(name), p);
        return p;
    }

    @ParameterizedTest
    @ValueSource(strings = {"tone.mp3", "tone.wav", "tone.m4a", "video-with-audio.mp4"})
    void everySupportedTypeBecomesAStandardMp3(String fixture) throws Exception {
        Path source = copy(fixture);

        var result = engine.render(source, dir);

        MediaInfo info = probe.probe(result.output());
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat(info.bitrate()).isBetween(160_000L, 220_000L);
        assertThat(Math.abs(info.durationMs() - probe.probe(source).durationMs())).isLessThanOrEqualTo(1000);
        assertThat(result.sizeBytes()).isEqualTo(Files.size(result.output())).isPositive();
        assertThat(result.durationMs()).isEqualTo((int) info.durationMs());
    }

    @Test
    void theVideoIsDropped() throws Exception {
        var result = engine.render(copy("video-with-audio.mp4"), dir);

        var streams = executor.run(List.of("ffprobe", "-v", "error", "-select_streams", "v", "-show_entries",
                "stream=codec_type", "-of", "csv=p=0", result.output().toString()), null, Duration.ofSeconds(20), 4096);
        assertThat(new String(streams.stdout(), StandardCharsets.UTF_8).trim()).isEmpty();
    }

    @Test
    void metadataOfTheSourceDoesNotSurvive() throws Exception {
        Path tagged = dir.resolve("tagged.mp3");
        var made = executor.run(List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i",
                FIXTURES.resolve("tone.mp3").toAbsolutePath().toString(), "-c", "copy", "-metadata",
                "title=SECRET-TITLE-123", "-metadata", "artist=SECRET-ARTIST", tagged.toAbsolutePath().toString()),
                null, Duration.ofSeconds(30), 0);
        assertThat(made.succeeded()).isTrue();
        assertThat(Files.readAllBytes(tagged)).as("the fixture really carries the tag")
                .containsSequence("SECRET-TITLE-123".getBytes(StandardCharsets.UTF_8));
        Path source = dir.resolve("source");
        Files.move(tagged, source);

        var result = engine.render(source, dir);

        String bytes = new String(Files.readAllBytes(result.output()), StandardCharsets.ISO_8859_1);
        assertThat(bytes).doesNotContain("SECRET-TITLE-123").doesNotContain("SECRET-ARTIST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"corrupt.mp3", "text-named.mp3", "video-no-audio.mp4"})
    void aFileThatIsNotUsableAudioFailsCleanly(String fixture) throws Exception {
        Path source = copy(fixture);

        EngineException e = assertThrows(EngineException.class, () -> engine.render(source, dir));

        assertThat(e.code()).isEqualTo("EDIT_FAILED");
        assertThat(dir.resolve("result.mp3")).doesNotExist();
    }

    @Test
    void aRunThatIsTooSlowIsKilled() throws Exception {
        // A one second limit on a long generated source: FFmpeg cannot finish, the engine must give up and report it.
        Path long1 = dir.resolve("source");
        var made = executor.run(List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "anoisesrc=d=3600:c=pink:r=44100", "-t", "3600", "-c:a", "pcm_s16le", "-f", "wav",
                long1.toAbsolutePath().toString()), null, Duration.ofSeconds(120), 0);
        assertThat(made.succeeded()).isTrue();
        var tooSlow = new FfmpegEditEngine(executor, probe, "ffmpeg", 1);

        long started = System.nanoTime();
        EngineException e = assertThrows(EngineException.class, () -> tooSlow.render(long1, dir));

        assertThat(e.code()).isEqualTo("EDIT_TIMEOUT");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(20));
    }
}
