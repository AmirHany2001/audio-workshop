package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class FfmpegMixCommandTest {

    @Test
    void everyInputIsScaledAndDelayedThenAddedWithoutDividing() {
        assertThat(FfmpegCommandBuilder.mixGraph(List.of(1.0, 0.5), List.of(0, 12000))).isEqualTo(
                "[0:a]volume=1.00,adelay=0|0[m0];[1:a]volume=0.50,adelay=12000|12000[m1];"
                        + "[m0][m1]amix=inputs=2:duration=longest:normalize=0,alimiter=limit=0.95[out]");
    }

    @Test
    void theCommandListsTheInputsInOrderAndEncodesOneStandardMp3() {
        List<String> cmd = FfmpegCommandBuilder.buildMix("ffmpeg", List.of(Path.of("a.mp3"), Path.of("b.mp3")),
                List.of(1.0, 1.0), List.of(0, 0), Path.of("out.mp3"));
        assertThat(cmd.indexOf(Path.of("a.mp3").toAbsolutePath().toString())).isLessThan(cmd.indexOf(Path.of("b.mp3").toAbsolutePath().toString()));
        assertThat(cmd).containsSubsequence("-map", "[out]").containsSubsequence("-c:a", "libmp3lame", "-b:a", "192k");
    }

    @Test
    void theResultEndsWhereTheLatestInputEnds() {
        assertThat(MixService.resultLengthMs(List.of(0L, 12000L), List.of(10000L, 10000L))).isEqualTo(22000);
        assertThat(MixService.resultLengthMs(List.of(0L, 1000L), List.of(10000L, 2000L))).isEqualTo(10000);
    }
}
