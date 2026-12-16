package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class FfmpegCommandBuilderTest {

    private final Path source = Path.of("work", "source");
    private final Path output = Path.of("work", "result.mp3");

    @Test
    void theCommandIsExactlyTheDesignedOne() {
        List<String> cmd = FfmpegCommandBuilder.convert("ffmpeg", source, output);

        assertThat(cmd).containsExactly("ffmpeg", "-hide_banner", "-nostdin", "-y", "-loglevel", "error",
                "-i", source.toAbsolutePath().toString(), "-vn", "-map", "0:a:0", "-map_metadata", "-1",
                "-ar", "44100", "-ac", "2", "-c:a", "libmp3lame", "-b:a", "192k", output.toAbsolutePath().toString());
    }

    @Test
    void aSuspiciousPathStaysOneArgumentAndNeverBecomesAnOption() {
        // Paths are made by the server, but even a hostile-looking one must stay a single list entry.
        Path odd = Path.of("work", "x -f lavfi; rm -rf");
        List<String> cmd = FfmpegCommandBuilder.convert("ffmpeg", odd, output);

        int i = cmd.indexOf("-i");
        assertThat(cmd.get(i + 1)).isEqualTo(odd.toAbsolutePath().toString());
        assertThat(cmd).doesNotContain("lavfi", "rm");
        assertThat(cmd.stream().filter(a -> a.equals("-i"))).hasSize(1);
    }

    @Test
    void thereIsNoShellAndNoVideo() {
        List<String> cmd = FfmpegCommandBuilder.convert("ffmpeg", source, output);

        assertThat(cmd).contains("-nostdin", "-vn").doesNotContain("sh", "-c", "bash");
    }
}
