package com.split.editing;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.split.platform.ProcessExecutor;
import java.time.Duration;
import java.util.List;

/** Skips a test when FFmpeg is missing, unless REQUIRE_FFMPEG=true (CI), where a skip becomes a failure. */
final class FfmpegSupport {

    private FfmpegSupport() {
    }

    static void requireFfmpeg() {
        boolean available;
        try {
            var run = new ProcessExecutor();
            available = run.run(List.of("ffmpeg", "-version"), null, Duration.ofSeconds(20), 0).succeeded()
                    && run.run(List.of("ffprobe", "-version"), null, Duration.ofSeconds(20), 0).succeeded();
        } catch (RuntimeException e) {
            available = false;
        }
        if (!available && "true".equals(System.getenv("REQUIRE_FFMPEG"))) {
            throw new AssertionError("ffmpeg is required (REQUIRE_FFMPEG=true) but is not installed");
        }
        assumeTrue(available, "ffmpeg is not installed");
    }
}
