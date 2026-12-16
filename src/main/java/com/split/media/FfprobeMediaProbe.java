package com.split.media;

import com.split.platform.ProcessExecutionException;
import com.split.platform.ProcessExecutor;
import com.split.platform.ProcessResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Runs {@code ffprobe} with JSON output and reads the first audio stream. The path is ours, never from a user. */
@Component
public class FfprobeMediaProbe implements MediaProbe {

    private static final int MAX_JSON_BYTES = 1024 * 1024;

    private final ProcessExecutor executor;
    private final ObjectMapper objectMapper;
    private final String ffprobePath;
    private final Duration timeout;

    public FfprobeMediaProbe(ProcessExecutor executor, ObjectMapper objectMapper,
            @Value("${app.ffmpeg.ffprobe-path:ffprobe}") String ffprobePath,
            @Value("${app.ffmpeg.probe-timeout-seconds:10}") long timeoutSeconds) {
        this.executor = executor;
        this.objectMapper = objectMapper;
        this.ffprobePath = ffprobePath;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    @Override
    public MediaInfo probe(Path file) {
        List<String> command = List.of(ffprobePath, "-v", "error", "-print_format", "json", "-show_format",
                "-show_streams", file.toAbsolutePath().toString());
        ProcessResult result;
        try {
            result = executor.run(command, null, timeout, MAX_JSON_BYTES);
        } catch (ProcessExecutionException e) {
            throw new MediaProbeException("ffprobe cannot be started", true, e);
        }
        if (result.timedOut()) {
            throw new MediaProbeException("ffprobe timed out");
        }
        if (result.exitCode() != 0) {
            throw new MediaProbeException("The file is not readable media");
        }
        if (result.stdoutTruncated()) {
            throw new MediaProbeException("ffprobe output is unexpectedly large");
        }
        return parse(result.stdout());
    }

    private MediaInfo parse(byte[] json) {
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (RuntimeException e) {
            throw new MediaProbeException("ffprobe returned unreadable output", false, e);
        }
        JsonNode format = root.path("format");
        JsonNode audio = null;
        for (JsonNode stream : root.path("streams")) {
            if ("audio".equals(stream.path("codec_type").asString(""))) {
                audio = stream;
                break;
            }
        }
        // Duration comes from the container: many MP3 streams do not carry their own.
        long durationMs = seconds(format.path("duration").asString(""));
        String formatName = format.path("format_name").asString("");
        if (audio == null) {
            return new MediaInfo(false, durationMs, "", -1, -1, -1, formatName);
        }
        long bitrate = parseLong(audio.path("bit_rate").asString(""));
        if (bitrate < 0) {
            bitrate = parseLong(format.path("bit_rate").asString(""));
        }
        return new MediaInfo(true, durationMs, audio.path("codec_name").asString(""),
                (int) parseLong(audio.path("sample_rate").asString("")), audio.path("channels").asInt(-1), bitrate,
                formatName);
    }

    private static long seconds(String value) {
        try {
            return Math.round(Double.parseDouble(value) * 1000);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
