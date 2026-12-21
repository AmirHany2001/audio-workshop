package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The merge command: inputs in order, one filter graph, nothing from a user but numbers and our own paths. */
class FfmpegMergeCommandTest {

    @Test
    void twoClipsWithACrossfadeUseOneAcrossfade() {
        assertThat(FfmpegCommandBuilder.mergeGraph(2, 2000)).isEqualTo("[0:a][1:a]acrossfade=d=2.000:c1=tri:c2=tri[out]");
    }

    @Test
    void threeClipsAreChainedOneAfterAnother() {
        assertThat(FfmpegCommandBuilder.mergeGraph(3, 1500)).isEqualTo(
                "[0:a][1:a]acrossfade=d=1.500:c1=tri:c2=tri[x1];[x1][2:a]acrossfade=d=1.500:c1=tri:c2=tri[out]");
    }

    @Test
    void noCrossfadeIsAPlainConcat() {
        assertThat(FfmpegCommandBuilder.mergeGraph(3, 0)).isEqualTo("[0:a][1:a][2:a]concat=n=3:v=0:a=1[out]");
    }

    @Test
    void theCommandListsTheInputsInOrderAndEncodesOneStandardMp3() {
        List<String> cmd = FfmpegCommandBuilder.buildMerge("ffmpeg", List.of(Path.of("a.mp3"), Path.of("b.mp3")), Path.of("out.mp3"), 2000);

        int a = cmd.indexOf(Path.of("a.mp3").toAbsolutePath().toString());
        int b = cmd.indexOf(Path.of("b.mp3").toAbsolutePath().toString());
        assertThat(a).isPositive().isLessThan(b);
        assertThat(cmd.get(a - 1)).isEqualTo("-i");
        assertThat(cmd).containsSubsequence("-map", "[out]").containsSubsequence("-ar", "44100", "-ac", "2", "-c:a", "libmp3lame", "-b:a", "192k");
        assertThat(cmd.get(cmd.size() - 1)).isEqualTo(Path.of("out.mp3").toAbsolutePath().toString());
    }

    @Test
    void theResultLengthIsTheSumLessOneCrossfadePerJoin() {
        assertThat(MergeService.resultLengthMs(180_000, 3, 2000)).isEqualTo(176_000);
        assertThat(MergeService.resultLengthMs(20_000, 2, 0)).isEqualTo(20_000);
    }
}
