package com.split.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.split.platform.ProcessExecutor;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the real ffprobe on tiny fixtures. Skipped (loudly, see the CI step) when ffprobe is not installed;
 * set REQUIRE_FFMPEG=true to turn a skip into a failure, as CI does.
 */
@Tag("ffmpeg")
class FfprobeMediaProbeTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    private final ProcessExecutor executor = new ProcessExecutor();
    private FfprobeMediaProbe probe;

    @BeforeEach
    void setUp() {
        probe = new FfprobeMediaProbe(executor, JsonMapper.builder().build(), "ffprobe", 20);
        boolean available;
        try {
            available = executor.run(List.of("ffprobe", "-version"), null, java.time.Duration.ofSeconds(20), 0)
                    .succeeded();
        } catch (RuntimeException e) {
            available = false;
        }
        if (!available && "true".equals(System.getenv("REQUIRE_FFMPEG"))) {
            throw new AssertionError("ffprobe is required (REQUIRE_FFMPEG=true) but is not installed");
        }
        assumeTrue(available, "ffprobe is not installed");
    }

    private MediaInfo probe(String name) {
        return probe.probe(FIXTURES.resolve(name));
    }

    @Test
    void mp3() {
        MediaInfo info = probe("tone.mp3");
        assertThat(info.hasAudio()).isTrue();
        assertThat(info.codec()).isEqualTo("mp3");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.channels()).isEqualTo(2);
        assertThat(info.durationMs()).isBetween(1900L, 2200L);
        assertThat(info.bitrate()).isBetween(100_000L, 140_000L);
    }

    @Test
    void wav() {
        MediaInfo info = probe("tone.wav");
        assertThat(info.hasAudio()).isTrue();
        assertThat(info.codec()).startsWith("pcm");
        assertThat(info.sampleRate()).isEqualTo(44100);
        assertThat(info.durationMs()).isBetween(1900L, 2100L);
    }

    @Test
    void m4a() {
        MediaInfo info = probe("tone.m4a");
        assertThat(info.hasAudio()).isTrue();
        assertThat(info.codec()).isEqualTo("aac");
        assertThat(info.durationMs()).isBetween(1900L, 2300L);
    }

    @Test
    void mp4WithVideoReportsTheAudioStream() {
        MediaInfo info = probe("video-with-audio.mp4");
        assertThat(info.hasAudio()).isTrue();
        assertThat(info.codec()).isEqualTo("aac");
    }

    @Test
    void mp4WithoutAudioIsValidButHasNoAudio() {
        MediaInfo info = probe("video-no-audio.mp4");
        assertThat(info.hasAudio()).isFalse();
        assertThat(info.durationMs()).isPositive();
    }

    @Test
    void corruptFileIsRejected() {
        assertThatThrownBy(() -> probe("corrupt.mp3")).isInstanceOf(MediaProbeException.class)
                .satisfies(e -> assertThat(((MediaProbeException) e).isNotInstalled()).isFalse());
    }

    @Test
    void textFileNamedMp3IsRejected() {
        assertThatThrownBy(() -> probe("text-named.mp3")).isInstanceOf(MediaProbeException.class);
    }

    @Test
    void missingFileIsRejected() {
        assertThatThrownBy(() -> probe("does-not-exist.mp3")).isInstanceOf(MediaProbeException.class);
    }

    @Test
    void aMissingFfprobeIsReportedAsNotInstalled() {
        FfprobeMediaProbe broken = new FfprobeMediaProbe(executor, JsonMapper.builder().build(),
                "no-such-ffprobe-xyz", 5);
        assertThatThrownBy(() -> broken.probe(FIXTURES.resolve("tone.mp3")))
                .isInstanceOf(MediaProbeException.class)
                .satisfies(e -> assertThat(((MediaProbeException) e).isNotInstalled()).isTrue());
    }
}
