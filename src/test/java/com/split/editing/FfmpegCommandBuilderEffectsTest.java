package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The filter text for pitch, reverse, loop, eq and echo, and the fixed order they come in. */
class FfmpegCommandBuilderEffectsTest {

    private static EditPlan plan(Operation... ops) {
        return new EditPlan(List.of(ops), false);
    }

    private static String filters(long afterTrimMs, Operation... ops) {
        return FfmpegCommandBuilder.filters(plan(ops), afterTrimMs);
    }

    @Test
    void pitchChangesTheRateAndPutsTheSpeedBack() {
        // +12 semitones: double rate, half tempo. -12: half rate, double tempo.
        assertThat(filters(10_000, new Pitch(12))).isEqualTo("aresample=44100,asetrate=88200,aresample=44100,atempo=0.500000");
        assertThat(filters(10_000, new Pitch(-12))).isEqualTo("aresample=44100,asetrate=22050,aresample=44100,atempo=2.000000");
        // 2 semitones: 44100 * 2^(2/12) = 49500.6 -> 49501; the tempo is exactly 44100 / 49501
        assertThat(filters(10_000, new Pitch(2))).isEqualTo("aresample=44100,asetrate=49501,aresample=44100,atempo=0.890891");
    }

    @Test
    void reverseAndLoopAreSimpleFilters() {
        assertThat(filters(10_000, new Reverse())).isEqualTo("areverse");
        assertThat(filters(10_000, new Loop(3))).isEqualTo("aloop=loop=2:size=2147483647");
    }

    @Test
    void anEqWritesOnlyTheBandsThatChangeAndLimitsABoost() {
        assertThat(filters(10_000, new Eq(List.of(0.0, 0.0, 4.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -3.0)))).isEqualTo(
                "equalizer=f=125:t=o:w=0.7:g=4.50,equalizer=f=16000:t=o:w=0.7:g=-3.00,alimiter=limit=0.95");
        // only cuts: nothing can clip, so no limiter
        assertThat(filters(10_000, new Eq(List.of(-6.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)))).isEqualTo(
                "equalizer=f=31:t=o:w=0.7:g=-6.00");
    }

    @Test
    void anEchoIsWrittenWithAPointNotAComma() {
        assertThat(filters(10_000, new Echo(300, 0.45))).isEqualTo("aecho=0.8:0.9:300:0.45,alimiter=limit=0.95");
    }

    @Test
    void theOrderIsFixedWhateverOrderTheRequestHad() {
        List<Operation> forwards = List.of(new Speed(1.5), new Pitch(12), new Reverse(), new Loop(2), new Echo(100, 0.5),
                new Fade(0, 1000), new Volume(-3), new Normalize());
        List<Operation> backwards = new java.util.ArrayList<>(forwards);
        java.util.Collections.reverse(backwards);

        String a = FfmpegCommandBuilder.filters(new EditPlan(forwards, false), 6000);
        String b = FfmpegCommandBuilder.filters(new EditPlan(backwards, false), 6000);

        assertThat(a).isEqualTo(b);
        assertThat(a.indexOf("atempo=1.5")).isLessThan(a.indexOf("asetrate"));
        assertThat(a.indexOf("asetrate")).isLessThan(a.indexOf("areverse"));
        assertThat(a.indexOf("areverse")).isLessThan(a.indexOf("aloop"));
        assertThat(a.indexOf("aloop")).isLessThan(a.indexOf("aecho"));
        assertThat(a.indexOf("aecho")).isLessThan(a.indexOf("afade"));
        assertThat(a.indexOf("afade")).isLessThan(a.indexOf("volume="));
        assertThat(a.indexOf("volume=")).isLessThan(a.indexOf("loudnorm"));
    }

    @Test
    void theFadeOutStartsNearTheEndOfTheLoopedResult() {
        // 6 s, double speed = 3 s, looped 2 times = 6 s; a 1 s fade out starts at 5 s
        String f = filters(6000, new Speed(2.0), new Loop(2), new Fade(0, 1000));
        assertThat(f).contains("afade=t=out:st=5.000:d=1.000");
    }

    @Test
    void theLengthOfAPlanCountsTheLoop() {
        assertThat(plan(new Speed(2.0), new Loop(3)).resultLengthMs(6000)).isEqualTo(9000);
        assertThat(plan(new Pitch(5), new Reverse()).resultLengthMs(6000)).isEqualTo(6000);
        assertThat(plan(new Echo(300, 0.5)).resultLengthMs(6000)).as("the echo rings on for one delay").isEqualTo(6300);
        assertThat(plan(new Speed(2.0), new Loop(2), new Echo(100, 0.5)).resultLengthMs(6000)).isEqualTo(6100);
    }

    @Test
    void aPlanWithAnyNewKindNeedsFilters() {
        assertThat(plan(new Pitch(1)).needsFilters()).isTrue();
        assertThat(plan(new Reverse()).needsFilters()).isTrue();
        assertThat(plan(new Trim(0, 2000)).needsFilters()).isFalse();
    }

    @Test
    void theReadyMadeEffectsWriteTheirStrengthAndComeInTheirPlace() {
        assertThat(filters(10_000, new NoiseGate(Strength.STRONG)))
                .isEqualTo("agate=threshold=0.0316:ratio=4:range=0.01:attack=5:release=150");
        assertThat(filters(10_000, new Compressor(Strength.LIGHT)))
                .isEqualTo("acompressor=threshold=0.125:ratio=2:attack=20:release=250:makeup=1.5,alimiter=limit=0.95");
        String all = filters(10_000, new Echo(100, 0.5), new Chorus(Strength.MEDIUM), new Compressor(Strength.MEDIUM),
                new NoiseGate(Strength.MEDIUM), new Loop(2));
        assertThat(all.indexOf("aloop")).isLessThan(all.indexOf("agate"));
        assertThat(all.indexOf("agate")).isLessThan(all.indexOf("acompressor"));
        assertThat(all.indexOf("acompressor")).isLessThan(all.indexOf("chorus"));
        assertThat(all.indexOf("chorus")).isLessThan(all.indexOf("aecho"));
        // the chorus tail is cut at the looped length (20 s), the echo tail comes after it
        assertThat(all).contains("atrim=end=20");
    }

    @Test
    void denoiseComesFirstAndItsStrengthIsTheMix() {
        String chain = filters(10_000, new Speed(2), new Denoise(Strength.MEDIUM));

        assertThat(chain).startsWith("aresample=48000,apad=pad_len=480,arnndn=m=speech-denoise.rnnn:mix=0.8,"
                + "atrim=start_sample=480,asetpts=PTS-STARTPTS,aresample=44100,atempo=2.000000");
    }
}
