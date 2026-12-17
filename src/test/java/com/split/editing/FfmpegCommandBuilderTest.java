package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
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

    @Test
    void aTrimAfterTheInputMakesAnExactCutAndEncodesOnce() {
        List<String> cmd = FfmpegCommandBuilder.build("ffmpeg", source, output, new Trim(2000, 5500), false);

        assertThat(cmd).containsExactly("ffmpeg", "-hide_banner", "-nostdin", "-y", "-loglevel", "error",
                "-i", source.toAbsolutePath().toString(), "-ss", "2.000", "-t", "3.500",
                "-vn", "-map", "0:a:0", "-map_metadata", "-1", "-ar", "44100", "-ac", "2",
                "-c:a", "libmp3lame", "-b:a", "192k", output.toAbsolutePath().toString());
    }

    @Test
    void copyModeCutsTheCompressedDataWithoutEncoding() {
        List<String> cmd = FfmpegCommandBuilder.build("ffmpeg", source, output, new Trim(1250, 4000), true);

        assertThat(cmd).containsExactly("ffmpeg", "-hide_banner", "-nostdin", "-y", "-loglevel", "error",
                "-ss", "1.250", "-i", source.toAbsolutePath().toString(), "-t", "2.750",
                "-vn", "-map", "0:a:0", "-map_metadata", "-1", "-c:a", "copy", output.toAbsolutePath().toString());
        assertThat(cmd).doesNotContain("libmp3lame", "-b:a");
    }

    @Test
    void copyModeWithoutATrimIsAProgrammingError() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> FfmpegCommandBuilder.build("ffmpeg", source, output, null, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void secondsAreFormattedWithADotWhateverTheLocale() {
        java.util.Locale old = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"));
            assertThat(FfmpegCommandBuilder.seconds(5)).isEqualTo("0.005");
            assertThat(FfmpegCommandBuilder.seconds(61_250)).isEqualTo("61.250");
        } finally {
            java.util.Locale.setDefault(old);
        }
    }

    // ---- the filter chain -----------------------------------------------------------------------------------------

    private static EditPlan plan(Operation... ops) {
        return new EditPlan(List.of(ops), false);
    }

    @Test
    void noFilterOperationMeansNoFilterChain() {
        assertThat(FfmpegCommandBuilder.filters(plan(), 10_000)).isNull();
        assertThat(FfmpegCommandBuilder.filters(plan(new Trim(0, 2000)), 2000)).isNull();
    }

    @Test
    void eachFilterIsWrittenWithFixedNumbers() {
        assertThat(FfmpegCommandBuilder.filters(plan(new Speed(1.25)), 10_000)).isEqualTo("atempo=1.250000");
        assertThat(FfmpegCommandBuilder.filters(plan(new Volume(-6.5)), 10_000)).isEqualTo("volume=-6.50dB");
        assertThat(FfmpegCommandBuilder.filters(plan(new Normalize()), 10_000)).isEqualTo("loudnorm=I=-16:TP=-1.5:LRA=11");
        assertThat(FfmpegCommandBuilder.filters(plan(new Fade(1500, 0)), 10_000)).isEqualTo("afade=t=in:st=0:d=1.500");
        assertThat(FfmpegCommandBuilder.filters(plan(new Fade(0, 2000)), 10_000)).isEqualTo("afade=t=out:st=8.000:d=2.000");
    }

    @Test
    void theFadeOutStartsCountedFromTheEndOfTheResultAfterTheSpeedChange() {
        // 10 s at double speed is a 5 s result: a 1 s fade out starts at 4 s
        assertThat(FfmpegCommandBuilder.filters(plan(new Speed(2.0), new Fade(0, 1000)), 10_000))
                .isEqualTo("atempo=2.000000,afade=t=out:st=4.000:d=1.000");
    }

    @Test
    void theOrderIsAlwaysSpeedFadeVolumeNormalizeWhateverOrderTheRequestHad() {
        List<Operation> forward = List.of(new Speed(1.5), new Fade(500, 500), new Volume(3), new Normalize());
        List<Operation> backward = new ArrayList<>(forward);
        java.util.Collections.reverse(backward);

        String expected = "atempo=1.500000,afade=t=in:st=0:d=0.500,afade=t=out:st=6.167:d=0.500,volume=3.00dB,"
                + "loudnorm=I=-16:TP=-1.5:LRA=11";
        assertThat(FfmpegCommandBuilder.filters(new EditPlan(forward, false), 10_000)).isEqualTo(expected);
        assertThat(FfmpegCommandBuilder.filters(new EditPlan(backward, false), 10_000)).isEqualTo(expected);
    }

    @Test
    void aBoostGetsALimiterButANormalizedBoostDoesNot() {
        assertThat(FfmpegCommandBuilder.filters(plan(new Volume(6)), 10_000)).isEqualTo("volume=6.00dB,alimiter=limit=0.95");
        assertThat(FfmpegCommandBuilder.filters(plan(new Volume(-6)), 10_000)).doesNotContain("alimiter");
        assertThat(FfmpegCommandBuilder.filters(plan(new Volume(6), new Normalize()), 10_000)).doesNotContain("alimiter");
    }

    @Test
    void theFilterChainGoesInAfterTheInputAndNeverInCopyMode() {
        List<String> cmd = FfmpegCommandBuilder.build("ffmpeg", source, output, new Trim(0, 4000), false, "atempo=2.000000");

        // the cut comes BEFORE the input, so it happens before the filters (a speed change must not shorten the cut)
        assertThat(cmd).containsSequence("-ss", "0.000", "-t", "4.000", "-i", source.toAbsolutePath().toString(),
                "-af", "atempo=2.000000", "-vn");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> FfmpegCommandBuilder.build("ffmpeg", source, output, new Trim(0, 4000), true, "atempo=2.000000"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theNumbersDoNotDependOnTheLocale() {
        java.util.Locale before = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"));
            assertThat(FfmpegCommandBuilder.filters(plan(new Speed(1.5), new Volume(2.5)), 10_000))
                    .isEqualTo("atempo=1.500000,volume=2.50dB,alimiter=limit=0.95");
        } finally {
            java.util.Locale.setDefault(before);
        }
    }
}
