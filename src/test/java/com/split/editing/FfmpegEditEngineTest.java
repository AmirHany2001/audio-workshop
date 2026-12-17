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

    /** A 10 second standard MP3 (what an earlier edit leaves behind), made with FFmpeg itself. */
    private Path standardTenSeconds() {
        Path p = dir.resolve("standard.mp3");
        var made = executor.run(List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "anoisesrc=d=10:c=pink:r=44100", "-ac", "2", "-ar", "44100", "-c:a", "libmp3lame", "-b:a", "192k",
                p.toAbsolutePath().toString()), null, Duration.ofSeconds(60), 0);
        assertThat(made.succeeded()).isTrue();
        return p;
    }

    private static boolean containsChunk(byte[] whole, byte[] part, int from, int length) {
        String haystack = new String(whole, StandardCharsets.ISO_8859_1);
        String needle = new String(part, from, length, StandardCharsets.ISO_8859_1);
        return haystack.contains(needle);
    }

    @Test
    void aTrimOfAnyUploadGivesTheRequestedLength() throws Exception {
        var result = engine.render(copy("tone.wav"), dir,
                new EditPlan(List.of(new Trim(500, 1500)), false));

        MediaInfo info = probe.probe(result.output());
        assertThat(info.durationMs()).isBetween(900L, 1100L);
        assertThat(info.codec()).isEqualTo("mp3");
    }

    @Test
    void aTrimFromTwoToFiveSecondsGivesAboutThreeSeconds() throws Exception {
        Path source = standardTenSeconds();

        var result = engine.render(source, dir, new EditPlan(List.of(new Trim(2000, 5000)), false));

        MediaInfo info = probe.probe(result.output());
        assertThat(info.durationMs()).isBetween(2950L, 3100L);
        assertThat(info.bitrate()).isBetween(160_000L, 220_000L);
    }

    @Test
    void trimmingAStandardResultCutsItWithoutEncodingAgain() throws Exception {
        Path source = standardTenSeconds();
        byte[] sourceBytes = Files.readAllBytes(source);

        var result = engine.render(source, dir, new EditPlan(List.of(new Trim(2000, 6000)), true));

        MediaInfo info = probe.probe(result.output());
        assertThat(info.durationMs()).isBetween(3900L, 4100L);
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        // The proof: the compressed bytes in the middle of the result are found, unchanged, inside the source.
        byte[] out = Files.readAllBytes(result.output());
        assertThat(containsChunk(sourceBytes, out, out.length / 2, 4000)).as("bytes are copied, not re-made").isTrue();
    }

    @Test
    void theSameTrimWithEncodingDoesNotCopyTheBytes() throws Exception {
        Path source = standardTenSeconds();
        byte[] sourceBytes = Files.readAllBytes(source);

        var result = engine.render(source, dir, new EditPlan(List.of(new Trim(2000, 6000)), false));

        byte[] out = Files.readAllBytes(result.output());
        assertThat(containsChunk(sourceBytes, out, out.length / 2, 4000)).as("a real encode makes new bytes").isFalse();
    }

    // ---- speed, fade, volume, normalize (measured with ffmpeg's own volumedetect and ffprobe) ------------------------

    private double meanVolume(Path file, double startSeconds, double seconds) throws Exception {
        var r = executor.run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-ss", String.valueOf(startSeconds), "-t",
                String.valueOf(seconds), "-i", file.toString(), "-af", "volumedetect", "-f", "null", "-"), null,
                Duration.ofSeconds(30), 1 << 16);
        var m = java.util.regex.Pattern.compile("mean_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).as("volumedetect output: " + r.stderrTail()).isTrue();
        return Double.parseDouble(m.group(1));
    }

    private EditEngine.EngineResult render(Operation... ops) throws Exception {
        return engine.render(copy("tone.mp3"), dir, new EditPlan(List.of(ops), false));
    }

    @Test
    void doubleSpeedHalvesTheLengthAndHalfSpeedDoublesIt() throws Exception {
        assertThat((double) render(new Speed(2.0)).durationMs()).isBetween(900.0, 1150.0);
        Files.delete(dir.resolve("source"));
        assertThat((double) render(new Speed(0.5)).durationMs()).isBetween(3900.0, 4150.0);
    }

    @Test
    void aFadeInMakesTheStartQuietAndLeavesTheMiddleAlone() throws Exception {
        double plain = meanVolume(render().output(), 0.9, 0.2);
        Files.delete(dir.resolve("source"));
        var faded = render(new Fade(1000, 0)).output();

        assertThat(meanVolume(faded, 0.0, 0.15)).as("start of a 1 s fade in").isLessThan(plain - 10);
        assertThat(meanVolume(faded, 1.2, 0.5)).as("after the fade").isBetween(plain - 2, plain + 2);
    }

    @Test
    void aFadeOutMakesTheEndQuiet() throws Exception {
        double plain = meanVolume(render().output(), 0.2, 0.3);
        Files.delete(dir.resolve("source"));
        var faded = render(new Fade(0, 1000)).output();

        assertThat(meanVolume(faded, 1.85, 0.1)).as("end of a 1 s fade out").isLessThan(plain - 10);
        assertThat(meanVolume(faded, 0.2, 0.3)).as("before the fade").isBetween(plain - 2, plain + 2);
    }

    @Test
    void volumeMovesTheLevelByTheGivenDecibels() throws Exception {
        double plain = meanVolume(render().output(), 0.2, 1.0);
        Files.delete(dir.resolve("source"));
        double louder = meanVolume(render(new Volume(6)).output(), 0.2, 1.0);
        Files.delete(dir.resolve("source"));
        double quieter = meanVolume(render(new Volume(-12)).output(), 0.2, 1.0);

        assertThat(louder - plain).isBetween(4.5, 7.5);
        assertThat(plain - quieter).isBetween(10.5, 13.5);
    }

    @Test
    void normalizeRaisesAQuietClipTowardsTheTarget() throws Exception {
        double plain = meanVolume(render().output(), 0.2, 1.5);   // the fixture is quiet (about -24 dB)
        Files.delete(dir.resolve("source"));
        double normalized = meanVolume(render(new Normalize()).output(), 0.2, 1.5);

        assertThat(normalized).isGreaterThan(plain + 3);
    }

    @Test
    void everyOperationTogetherStillGivesAStandardMp3OfTheExpectedLength() throws Exception {
        var result = render(new Trim(0, 1800), new Speed(1.2), new Fade(200, 200), new Volume(3), new Normalize());

        MediaInfo info = probe.probe(result.output());
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat((double) info.durationMs()).isBetween(1300.0, 1700.0);   // 1800 / 1.2 = 1500
    }

    @Test
    void aTrimWithAFilterIsNotCutInCopyMode() throws Exception {
        // a standard source and a trim would be copied, but a volume change needs the audio decoded
        Path standard = copy("tone.mp3");
        var firstPass = engine.render(standard, dir);
        Path again = dir.resolve("again");
        Files.copy(firstPass.output(), again);

        var result = engine.render(again, dir, new EditPlan(List.of(new Trim(0, 1500), new Volume(-12)), true));

        double plain = meanVolume(again, 0.2, 1.0);
        assertThat(meanVolume(result.output(), 0.2, 1.0)).as("the volume was applied").isLessThan(plain - 9);
    }

    @Test
    void aTrimIsAppliedBeforeASlowDownSoTheCutIsNotShortened() throws Exception {
        // 1 s cut of the 2 s tone, at half speed: the result is 2 s. If the cut limited the OUTPUT it would be 1 s.
        var result = render(new Trim(0, 1000), new Speed(0.5));

        assertThat((double) result.durationMs()).isBetween(1850.0, 2150.0);
    }

    @Test
    void theResultLengthMustMatchWhatTheOperationsPromise() throws Exception {
        var plan = new EditPlan(List.of(new Trim(0, 1500), new Speed(1.25), new Fade(200, 200), new Normalize()), false);

        var result = engine.render(copy("tone.mp3"), dir, plan);

        assertThat((double) result.durationMs()).isBetween(1100.0, 1300.0);   // 1500 / 1.25 = 1200
    }
}
