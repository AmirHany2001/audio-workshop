package com.split.editing;

import com.split.media.MediaInfo;
import com.split.media.MediaProbe;
import com.split.media.MediaProbeException;
import com.split.platform.ProcessExecutionException;
import com.split.platform.ProcessExecutor;
import com.split.platform.ProcessResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The real engine: runs FFmpeg and checks what it produced with ffprobe. It touches no database. The FFmpeg output of a
 * failure (stderr tail) goes to the log only, never to the user.
 */
@Component
class FfmpegEditEngine implements EditEngine {

    /** The result may differ from the source by at most this much (a cut-off decode would be far shorter). */
    static final long DURATION_TOLERANCE_MS = 500;
    /** Longer results may differ by this share of their length (encoder padding, filter delay). */
    static final double DURATION_TOLERANCE_SHARE = 0.03;

    private static final Logger log = LoggerFactory.getLogger(FfmpegEditEngine.class);

    private final ProcessExecutor executor;
    private final MediaProbe probe;
    private final String ffmpegPath;
    private final Duration timeout;

    FfmpegEditEngine(ProcessExecutor executor, MediaProbe probe,
            @Value("${app.ffmpeg.ffmpeg-path:ffmpeg}") String ffmpegPath,
            @Value("${app.ffmpeg.edit-timeout-seconds:300}") long timeoutSeconds) {
        this.executor = executor;
        this.probe = probe;
        this.ffmpegPath = ffmpegPath;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    @Override
    public EngineResult render(Path source, Path workDir, EditPlan plan) throws EngineException {
        MediaInfo sourceInfo = probeOrFail(source, "EDIT_FAILED");
        if (!sourceInfo.hasAudio()) {
            throw new EngineException("EDIT_FAILED", "The source has no audio stream");
        }
        Path output = workDir.resolve("result.mp3");
        Trim trim = plan.trim();
        boolean copy = trim != null && plan.ops().size() == 1 && plan.sourceIsStandardMp3();
        long afterTrimMs = trim != null ? trim.endMs() - trim.startMs() : sourceInfo.durationMs();
        long expectedMs = plan.resultLengthMs(afterTrimMs);
        String filters = FfmpegCommandBuilder.filters(plan, afterTrimMs);
        if (plan.denoise() != null) {
            copyDenoiseModel(workDir);
        }
        List<String> command = FfmpegCommandBuilder.build(ffmpegPath, source, output, trim, copy, filters);
        return execute(command, workDir, output, expectedMs);
    }

    @Override
    public EngineResult merge(List<Path> sources, Path workDir, int crossfadeMs) throws EngineException {
        long expectedMs = 0;
        for (Path source : sources) {
            MediaInfo info = probeOrFail(source, "EDIT_FAILED");
            if (!info.hasAudio()) {
                throw new EngineException("EDIT_FAILED", "A clip to merge has no audio stream");
            }
            expectedMs += info.durationMs();
        }
        expectedMs -= (long) (sources.size() - 1) * crossfadeMs;
        Path output = workDir.resolve("result.mp3");
        return execute(FfmpegCommandBuilder.buildMerge(ffmpegPath, sources, output, crossfadeMs), workDir, output, expectedMs);
    }

    @Override
    public EngineResult mix(List<Path> sources, List<Double> gains, List<Integer> startsMs, Path workDir)
            throws EngineException {
        long expectedMs = 0;
        for (int i = 0; i < sources.size(); i++) {
            MediaInfo info = probeOrFail(sources.get(i), "EDIT_FAILED");
            if (!info.hasAudio()) {
                throw new EngineException("EDIT_FAILED", "A clip to mix has no audio stream");
            }
            expectedMs = Math.max(expectedMs, startsMs.get(i) + info.durationMs());
        }
        Path output = workDir.resolve("result.mp3");
        return execute(FfmpegCommandBuilder.buildMix(ffmpegPath, sources, gains, startsMs, output), workDir, output, expectedMs);
    }

    /** FFmpeg reads the model from a file, and in the packaged application it is only an entry inside the jar. */
    private static void copyDenoiseModel(Path workDir) throws EngineException {
        String name = FfmpegCommandBuilder.DENOISE_MODEL;
        try (InputStream model = FfmpegEditEngine.class.getResourceAsStream("/models/" + name)) {
            Files.copy(Objects.requireNonNull(model, name), workDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new EngineException("EDIT_FAILED", "The noise model cannot be written", e);
        }
    }

    private EngineResult execute(List<String> command, Path workDir, Path output, long expectedMs) throws EngineException {
        ProcessResult result;
        try {
            result = executor.run(command, workDir, timeout, 0);
        } catch (ProcessExecutionException e) {
            throw new EngineException("ENGINE_NOT_INSTALLED", "FFmpeg cannot be started", e);
        }
        if (result.timedOut()) {
            throw new EngineException("EDIT_TIMEOUT", "FFmpeg did not finish in " + timeout.toSeconds() + " s");
        }
        if (result.exitCode() != 0) {
            log.warn("ffmpeg_failed exit={} stderr={}", result.exitCode(), result.stderrTail());
            // 128 and above: the system killed it with a signal (most often out of memory). That can pass on a retry,
            // unlike a damaged file, which exits with a small code every time.
            String code = result.exitCode() >= 128 ? "EDIT_CRASHED" : "EDIT_FAILED";
            throw new EngineException(code, "FFmpeg exited with code " + result.exitCode());
        }
        MediaInfo out = probeOrFail(output, "OUTPUT_INVALID");
        verify(out, expectedMs);
        try {
            return new EngineResult(output, Files.size(output), (int) out.durationMs(), "audio/mpeg");
        } catch (IOException e) {
            throw new EngineException("OUTPUT_INVALID", "The result cannot be read", e);
        }
    }

    private MediaInfo probeOrFail(Path file, String code) throws EngineException {
        try {
            return probe.probe(file);
        } catch (MediaProbeException e) {
            throw new EngineException(e.isNotInstalled() ? "ENGINE_NOT_INSTALLED" : code, e.getMessage(), e);
        }
    }

    private static void verify(MediaInfo out, long expectedMs) throws EngineException {
        boolean standard = out.hasAudio() && "mp3".equals(out.codec()) && out.sampleRate() == FfmpegCommandBuilder.SAMPLE_RATE
                && out.channels() == FfmpegCommandBuilder.CHANNELS;
        if (!standard) {
            throw new EngineException("OUTPUT_INVALID", "The result is not a standard MP3");
        }
        if (out.durationMs() <= 0 || Math.abs(out.durationMs() - expectedMs) > Math.max(DURATION_TOLERANCE_MS, expectedMs * DURATION_TOLERANCE_SHARE)) {
            throw new EngineException("OUTPUT_INVALID", "The result has the wrong length");
        }
    }
}
