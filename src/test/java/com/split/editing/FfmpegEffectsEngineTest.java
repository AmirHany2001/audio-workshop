package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.media.FfprobeMediaProbe;
import com.split.media.MediaInfo;
import com.split.platform.ProcessExecutor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** The new effects through the real FFmpeg, measured with ffprobe and by reading the decoded samples. */
@Tag("ffmpeg")
class FfmpegEffectsEngineTest {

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

    private EditEngine.EngineResult render(Path source, Operation... ops) throws Exception {
        Path work = Files.createTempDirectory(dir, "w");
        return engine.render(source, work, new EditPlan(List.of(ops), false));
    }

    private Path tone() throws Exception {
        Path p = Files.createTempFile(dir, "src", ".mp3");
        Files.copy(FIXTURES.resolve("tone.mp3"), p, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return p;
    }

    private double meanVolume(Path file, double startSeconds, double seconds) throws Exception {
        var r = executor.run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-ss", String.valueOf(startSeconds), "-t",
                String.valueOf(seconds), "-i", file.toString(), "-af", "volumedetect", "-f", "null", "-"), null,
                Duration.ofSeconds(30), 1 << 16);
        var m = java.util.regex.Pattern.compile("mean_volume: (-?[0-9.]+) dB").matcher(r.stderrTail());
        assertThat(m.find()).as("volumedetect output: " + r.stderrTail()).isTrue();
        return Double.parseDouble(m.group(1));
    }

    /** How many times the left channel crosses zero: proportional to the pitch of a plain tone. */
    private int zeroCrossings(Path file) throws Exception {
        Path pcm = dir.resolve("pcm-" + System.nanoTime() + ".raw");
        executor.run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-y", "-i", file.toString(), "-af", "pan=mono|c0=c0",
                "-f", "s16le", pcm.toString()), null, Duration.ofSeconds(30), 1 << 16);
        byte[] b = Files.readAllBytes(pcm);
        int crossings = 0;
        int prev = 0;
        for (int i = 0; i + 1 < b.length; i += 2) {
            int s = (short) ((b[i] & 0xff) | (b[i + 1] << 8));
            if ((prev < 0 && s >= 0) || (prev >= 0 && s < 0)) {
                crossings++;
            }
            prev = s;
        }
        return crossings;
    }

    @Test
    void pitchMovesTheToneButKeepsTheLength() throws Exception {
        var plain = render(tone());
        var up = render(tone(), new Pitch(12));
        var down = render(tone(), new Pitch(-12));

        assertThat((double) probe.probe(up.output()).durationMs()).isCloseTo(probe.probe(plain.output()).durationMs(), org.assertj.core.data.Offset.offset(80.0));
        assertThat((double) probe.probe(down.output()).durationMs()).isCloseTo(probe.probe(plain.output()).durationMs(), org.assertj.core.data.Offset.offset(80.0));
        double base = zeroCrossings(plain.output());
        assertThat(zeroCrossings(up.output()) / base).as("one octave up doubles the frequency").isBetween(1.85, 2.15);
        assertThat(zeroCrossings(down.output()) / base).as("one octave down halves it").isBetween(0.45, 0.55);
    }

    @Test
    void loopRepeatsTheClip() throws Exception {
        long one = probe.probe(render(tone()).output()).durationMs();
        long three = probe.probe(render(tone(), new Loop(3)).output()).durationMs();

        assertThat((double) three).isBetween(one * 3 - 150.0, one * 3 + 150.0);
    }

    @Test
    void reverseTurnsTheEndIntoTheStart() throws Exception {
        // First make a clip whose END is quiet (fade out), then reverse it: now the START is quiet.
        Path fadedOut = render(tone(), new Fade(0, 1000)).output();
        Path reversed = render(fadedOut, new Reverse()).output();
        double plainStart = meanVolume(render(tone()).output(), 0.2, 0.3);

        assertThat(meanVolume(reversed, 0.0, 0.1)).as("start of the reversed clip").isLessThan(plainStart - 10);
        assertThat(meanVolume(reversed, 1.8, 0.1)).as("end of the reversed clip is loud").isBetween(plainStart - 3, plainStart + 3);
    }

    @Test
    void anEqThatCutsEveryBandMakesTheClipQuieter() throws Exception {
        double plain = meanVolume(render(tone()).output(), 0.2, 1.0);
        Eq cut = new Eq(java.util.Collections.nCopies(10, -12.0));
        double quieter = meanVolume(render(tone(), cut).output(), 0.2, 1.0);

        assertThat(plain - quieter).as("the tone sits between two bands").isBetween(10.0, 15.0);
    }

    @Test
    void anEchoAddsOneDelayOfTailAndGivesAStandardMp3() throws Exception {
        long plain = probe.probe(render(tone()).output()).durationMs();
        var echoed = render(tone(), new Echo(300, 0.5));

        MediaInfo info = probe.probe(echoed.output());
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat((double) info.durationMs()).isCloseTo(plain + 300, org.assertj.core.data.Offset.offset(80.0));
    }

    @Test
    void everyKindTogetherStillGivesAStandardMp3OfTheExpectedLength() throws Exception {
        var result = render(tone(), new Trim(0, 1500), new Speed(1.25), new Pitch(3), new Reverse(), new Loop(2),
                new Eq(List.of(3.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -3.0)), new Echo(200, 0.4), new Fade(100, 100),
                new Volume(2), new Normalize());

        MediaInfo info = probe.probe(result.output());
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat((double) info.durationMs()).isBetween(2450.0, 2750.0);   // 1500 / 1.25 = 1200, looped twice = 2400, plus the 200 ms echo tail
    }

    @Test
    void theGateSilencesAQuietClipAndLeavesALoudOne() throws Exception {
        double loud = meanVolume(render(tone()).output(), 0.2, 1.0);
        Path quiet = render(tone(), new Volume(-35)).output();
        double before = meanVolume(render(quiet).output(), 0.2, 1.0);
        double after = meanVolume(render(quiet, new NoiseGate(Strength.STRONG)).output(), 0.2, 1.0);

        assertThat(before - after).as("quiet sound is pushed down").isGreaterThan(20.0);
        assertThat(meanVolume(render(tone(), new NoiseGate(Strength.STRONG)).output(), 0.2, 1.0))
                .isBetween(loud - 1, loud + 1);
    }

    @Test
    void theCompressorBringsQuietAndLoudCloser() throws Exception {
        // A loud and a quiet version, so that the loud one is well above the threshold.
        Path loud = render(tone(), new Volume(12)).output();
        Path quiet = render(tone(), new Volume(-12)).output();
        double apart = meanVolume(loud, 0.2, 1.0) - meanVolume(quiet, 0.2, 1.0);
        double together = meanVolume(render(loud, new Compressor(Strength.STRONG)).output(), 0.2, 1.0)
                - meanVolume(render(quiet, new Compressor(Strength.STRONG)).output(), 0.2, 1.0);

        assertThat(together).isLessThan(apart - 4);
    }

    @Test
    void theChorusKeepsTheLength() throws Exception {
        long plain = probe.probe(render(tone()).output()).durationMs();
        for (Strength level : Strength.values()) {
            long with = probe.probe(render(tone(), new Chorus(level)).output()).durationMs();
            assertThat((double) with).as(level.name()).isBetween(plain - 80.0, plain + 80.0);
        }
    }

    @Test
    void denoiseRemovesNoiseThatHasNoVoiceAndKeepsTheLength() throws Exception {
        Path noise = dir.resolve("noise.mp3");
        executor.run(List.of("ffmpeg", "-hide_banner", "-nostdin", "-y", "-f", "lavfi", "-i",
                "anoisesrc=color=pink:amplitude=0.2:duration=3:sample_rate=44100:seed=7", "-ac", "2", noise.toString()),
                null, Duration.ofSeconds(30), 1 << 16);
        var plain = render(noise);
        var clean = render(noise, new Denoise(Strength.STRONG));

        assertThat(meanVolume(plain.output(), 1.0, 1.5) - meanVolume(clean.output(), 1.0, 1.5)).isGreaterThan(10.0);
        assertThat((double) clean.durationMs()).isCloseTo(plain.durationMs(), org.assertj.core.data.Offset.offset(60.0));
    }
}
