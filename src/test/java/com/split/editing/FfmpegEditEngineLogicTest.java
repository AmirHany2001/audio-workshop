package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.split.media.MediaInfo;
import com.split.media.MediaProbe;
import com.split.media.MediaProbeException;
import com.split.platform.ProcessExecutionException;
import com.split.platform.ProcessExecutor;
import com.split.platform.ProcessResult;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The engine's decisions, with a fake process and a fake probe: runs everywhere, no FFmpeg needed. */
class FfmpegEditEngineLogicTest {

    private static final MediaInfo SOURCE = new MediaInfo(true, 10_000, "mp3", 44100, 2, 128_000, "mp3");
    private static final MediaInfo GOOD = new MediaInfo(true, 10_040, "mp3", 44100, 2, 192_000, "mp3");

    private final ProcessExecutor executor = mock(ProcessExecutor.class);
    private final MediaProbe probe = mock(MediaProbe.class);
    private FfmpegEditEngine engine;

    @TempDir
    Path dir;
    private Path source;

    @BeforeEach
    void setUp() throws Exception {
        engine = new FfmpegEditEngine(executor, probe, "ffmpeg", 5);
        source = Files.writeString(dir.resolve("source"), "x");
    }

    private static ProcessResult exit(int code, boolean timedOut) {
        return new ProcessResult(code, timedOut, "stderr text", new byte[0], false);
    }

    private void ffmpegWrites() {
        when(executor.run(anyList(), any(), any(), anyInt())).thenAnswer(inv -> {
            Files.writeString(dir.resolve("result.mp3"), "mp3 bytes");
            return exit(0, false);
        });
    }

    private EngineException failure() {
        return org.junit.jupiter.api.Assertions.assertThrows(EngineException.class, () -> engine.render(source, dir));
    }

    @Test
    void aGoodRunReturnsTheMeasuredResult() throws Exception {
        when(probe.probe(source)).thenReturn(SOURCE);
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(GOOD);
        ffmpegWrites();

        var result = engine.render(source, dir);

        assertThat(result.durationMs()).isEqualTo(10_040);
        assertThat(result.contentType()).isEqualTo("audio/mpeg");
        assertThat(result.sizeBytes()).isEqualTo("mp3 bytes".length());
    }

    @Test
    void aSourceWithoutAudioFails() {
        when(probe.probe(source)).thenReturn(new MediaInfo(false, 5000, "", -1, -1, -1, "mp4"));

        assertThat(failure().code()).isEqualTo("EDIT_FAILED");
    }

    @Test
    void anUnreadableSourceFails() {
        when(probe.probe(source)).thenThrow(new MediaProbeException("not media"));

        assertThat(failure().code()).isEqualTo("EDIT_FAILED");
    }

    @Test
    void aMissingProbeProgramIsAServerProblemNotABadFile() {
        when(probe.probe(source)).thenThrow(new MediaProbeException("no ffprobe", true, null));

        assertThat(failure().code()).isEqualTo("ENGINE_NOT_INSTALLED");
    }

    @Test
    void aMissingFfmpegIsReported() {
        when(probe.probe(source)).thenReturn(SOURCE);
        when(executor.run(anyList(), any(), any(), anyInt())).thenThrow(new ProcessExecutionException("cannot start", null));

        assertThat(failure().code()).isEqualTo("ENGINE_NOT_INSTALLED");
    }

    @Test
    void aTimeoutIsReported() {
        when(probe.probe(source)).thenReturn(SOURCE);
        when(executor.run(anyList(), any(), any(), anyInt())).thenReturn(exit(-1, true));

        assertThat(failure().code()).isEqualTo("EDIT_TIMEOUT");
    }

    @Test
    void aNonZeroExitFailsWithoutLeakingStderrIntoTheMessage() {
        when(probe.probe(source)).thenReturn(SOURCE);
        when(executor.run(anyList(), any(), any(), anyInt())).thenReturn(exit(1, false));

        EngineException e = failure();

        assertThat(e.code()).isEqualTo("EDIT_FAILED");
        assertThat(e.getMessage()).doesNotContain("stderr text");
    }

    @Test
    void aProcessKilledBySignalIsACrashNotADamagedFile() {
        when(probe.probe(source)).thenReturn(SOURCE);
        when(executor.run(anyList(), any(), any(), anyInt())).thenReturn(exit(137, false));
        assertThat(failure().code()).isEqualTo("EDIT_CRASHED");

        when(executor.run(anyList(), any(), any(), anyInt())).thenReturn(exit(1, false));
        assertThat(failure().code()).isEqualTo("EDIT_FAILED");
    }

    @Test
    void anOutputThatIsNotAStandardMp3IsRejected() {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 10_000, "aac", 44100, 2, 1, "m4a"));
        assertThat(failure().code()).isEqualTo("OUTPUT_INVALID");

        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 10_000, "mp3", 22050, 2, 1, "mp3"));
        assertThat(failure().code()).isEqualTo("OUTPUT_INVALID");

        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 10_000, "mp3", 44100, 1, 1, "mp3"));
        assertThat(failure().code()).isEqualTo("OUTPUT_INVALID");
    }

    @Test
    void anOutputWithTheWrongLengthIsRejected() {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 4_000, "mp3", 44100, 2, 1, "mp3"));

        assertThat(failure().code()).as("cut off half way").isEqualTo("OUTPUT_INVALID");
    }

    @Test
    void theToleranceIsHalfASecondOrThreePercentWhicheverIsLarger() throws Exception {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 9_500, "mp3", 44100, 2, 1, "mp3"));
        assertThat(engine.render(source, dir).durationMs()).isEqualTo(9_500);

        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 9_499, "mp3", 44100, 2, 1, "mp3"));
        assertThat(failure().code()).isEqualTo("OUTPUT_INVALID");
    }

    @Test
    void withATrimTheResultIsExpectedToBeAsLongAsTheCut() throws Exception {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 3_020, "mp3", 44100, 2, 1, "mp3"));

        var result = engine.render(source, dir, new EditPlan(java.util.List.of(new Trim(2000, 5000)), false));

        assertThat(result.durationMs()).isEqualTo(3_020);
    }

    @Test
    void aTrimThatCameOutAsLongAsTheWholeSourceIsRejected() {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 10_000, "mp3", 44100, 2, 1, "mp3"));

        EngineException e = org.junit.jupiter.api.Assertions.assertThrows(EngineException.class,
                () -> engine.render(source, dir, new EditPlan(java.util.List.of(new Trim(2000, 5000)), false)));

        assertThat(e.code()).isEqualTo("OUTPUT_INVALID");
    }

    @Test
    void copyModeIsUsedOnlyForALoneTrimOfAStandardSource() throws Exception {
        when(probe.probe(source)).thenReturn(SOURCE);
        ffmpegWrites();
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(new MediaInfo(true, 3_000, "mp3", 44100, 2, 1, "mp3"));
        var captor = org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        var trim = java.util.List.<Operation>of(new Trim(2000, 5000));

        engine.render(source, dir, new EditPlan(trim, true));
        engine.render(source, dir, new EditPlan(trim, false));
        when(probe.probe(dir.resolve("result.mp3"))).thenReturn(GOOD);   // no trim: as long as the source
        engine.render(source, dir, new EditPlan(java.util.List.of(), true));

        org.mockito.Mockito.verify(executor, org.mockito.Mockito.times(3)).run(captor.capture(), any(), any(), anyInt());
        @SuppressWarnings("unchecked")
        java.util.List<java.util.List<String>> commands = (java.util.List<java.util.List<String>>) (java.util.List<?>) captor.getAllValues();
        assertThat(commands.get(0)).contains("copy").doesNotContain("libmp3lame");
        assertThat(commands.get(1)).contains("libmp3lame").doesNotContain("copy");
        assertThat(commands.get(2)).as("no trim: always a real conversion").contains("libmp3lame");
    }
}
