package com.split.editing;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds the FFmpeg argument list. Pure: it runs nothing, so a plain unit test can check it. Only numbers fixed here
 * (or validated numbers of an operation) and server-made paths go in. No text from a user (title, file name) ever
 * reaches the list, so nothing a user types can become an FFmpeg option. One argument per list entry, never a shell
 * string.
 */
final class FfmpegCommandBuilder {

    /** The name of the noise model inside the working directory of FFmpeg (no path: a Windows drive colon would need escaping). */
    static final String DENOISE_MODEL = "speech-denoise.rnnn";

    static final int SAMPLE_RATE = 44100;
    static final int CHANNELS = 2;
    static final String BITRATE = "192k";

    private FfmpegCommandBuilder() {
    }

    /** Convert-only: first audio stream, no video, no metadata, standard MP3. */
    static List<String> convert(String ffmpegPath, Path source, Path output) {
        return build(ffmpegPath, source, output, null, false);
    }

    /**
     * @param trim null for "keep everything"
     * @param copy cut the already-compressed data as it is (no decoding, no second encoding, so no quality loss); only
     *             valid when the source is already the standard MP3 and the only operation is the trim
     */
    static List<String> build(String ffmpegPath, Path source, Path output, Trim trim, boolean copy) {
        return build(ffmpegPath, source, output, trim, copy, null);
    }

    /**
     * @param audioFilter the filter chain from {@link #filters}, or null for none (never together with {@code copy})
     */
    static List<String> build(String ffmpegPath, Path source, Path output, Trim trim, boolean copy, String audioFilter) {
        List<String> cmd = new ArrayList<>(List.of(ffmpegPath, "-hide_banner", "-nostdin", "-y", "-loglevel", "error"));
        if (copy) {
            if (audioFilter != null) {
                throw new IllegalArgumentException("copy mode cannot apply filters");
            }
            if (trim == null) {
                throw new IllegalArgumentException("copy mode needs a trim");
            }
            // Cut by the container: seek before the input, then take the duration. Every MP3 frame is a seek point.
            cmd.addAll(List.of("-ss", seconds(trim.startMs()), "-i", source.toAbsolutePath().toString(),
                    "-t", seconds(trim.endMs() - trim.startMs()),
                    "-vn", "-map", "0:a:0", "-map_metadata", "-1", "-c:a", "copy"));
        } else {
            if (trim != null && audioFilter != null) {
                // Before the input: the cut is made BEFORE the filters. (As output options, -t would limit the length
                // AFTER a speed change, and a slowed clip would be cut short.) FFmpeg still decodes up to the start
                // when it transcodes, so the cut is exact.
                cmd.addAll(List.of("-ss", seconds(trim.startMs()), "-t", seconds(trim.endMs() - trim.startMs()),
                        "-i", source.toAbsolutePath().toString()));
            } else {
                cmd.addAll(List.of("-i", source.toAbsolutePath().toString()));
                if (trim != null) {
                    // After the input: FFmpeg decodes up to the start, so the cut is exact (we encode anyway).
                    cmd.addAll(List.of("-ss", seconds(trim.startMs()), "-t", seconds(trim.endMs() - trim.startMs())));
                }
            }
            if (audioFilter != null) {
                cmd.addAll(List.of("-af", audioFilter));
            }
            cmd.addAll(List.of("-vn", "-map", "0:a:0", "-map_metadata", "-1", "-ar", String.valueOf(SAMPLE_RATE),
                    "-ac", String.valueOf(CHANNELS), "-c:a", "libmp3lame", "-b:a", BITRATE));
        }
        cmd.add(output.toAbsolutePath().toString());
        return List.copyOf(cmd);
    }

    private static long lengthBeforeEcho(EditPlan plan, long afterTrimMs) {
        Echo echo = plan.echo();
        return plan.resultLengthMs(afterTrimMs) - (echo == null ? 0 : echo.delayMs());
    }

    /**
     * The audio filter chain in the FIXED order: denoise, speed, pitch, reverse, loop, eq, echo, fade, volume, (limiter), normalize. (The trim is not a filter:
     * it is cut by -ss and -t before the filters see the audio.) The same list of operations always gives the same
     * chain, whatever order the user sent them in. Only validated numbers are written, formatted without a locale.
     *
     * @param afterTrimMs how long the audio is after the trim and before the speed change
     * @return null when the plan has no filter
     */
    static String filters(EditPlan plan, long afterTrimMs) {
        List<String> chain = new ArrayList<>();
        Denoise denoise = plan.denoise();
        if (denoise != null) {
            // First, so the model hears the voice as it was recorded. It works at 48 kHz and its output is 480 samples
            // (10 ms) late: pad the end, then cut the start. The model file is in the working directory of FFmpeg.
            double mix = switch (denoise.level()) {
                case LIGHT -> 0.6;
                case MEDIUM -> 0.8;
                case STRONG -> 1.0;
            };
            chain.add(String.format(Locale.ROOT, "aresample=48000,apad=pad_len=480,arnndn=m=%s:mix=%.1f,"
                    + "atrim=start_sample=480,asetpts=PTS-STARTPTS,aresample=%d", DENOISE_MODEL, mix, SAMPLE_RATE));
        }
        Speed speed = plan.speed();
        if (speed != null) {
            chain.add(String.format(Locale.ROOT, "atempo=%.6f", speed.factor()));
        }
        Pitch pitch = plan.pitch();
        if (pitch != null) {
            // Playing the samples at another rate shifts the pitch AND the speed; atempo then puts the speed back.
            // The rate is rounded to a whole number and atempo uses the same number, so the length stays exact.
            // aresample first: the source may not be 44.1 kHz.
            int rate = (int) Math.round(SAMPLE_RATE * Math.pow(2, pitch.semitones() / 12.0));
            chain.add("aresample=" + SAMPLE_RATE);
            chain.add("asetrate=" + rate);
            chain.add("aresample=" + SAMPLE_RATE);
            chain.add(String.format(Locale.ROOT, "atempo=%.6f", (double) SAMPLE_RATE / rate));
        }
        if (plan.reverse()) {
            chain.add("areverse");
        }
        Loop loop = plan.loop();
        if (loop != null) {
            // size: how many samples of the clip to keep for the repeats (more than the clip has, so all of it).
            chain.add("aloop=loop=" + (loop.times() - 1) + ":size=2147483647");
        }
        NoiseGate gate = plan.noiseGate();
        if (gate != null) {
            // Before the eq and the compressor, which would raise the hiss it is meant to remove.
            chain.add(switch (gate.level()) {
                case LIGHT -> "agate=threshold=0.0056:ratio=4:range=0.1:attack=5:release=150";   // under -45 dB
                case MEDIUM -> "agate=threshold=0.0126:ratio=4:range=0.03:attack=5:release=150"; // under -38 dB
                case STRONG -> "agate=threshold=0.0316:ratio=4:range=0.01:attack=5:release=150"; // under -30 dB
            });
        }
        Eq eq = plan.eq();
        boolean eqBoost = false;
        if (eq != null) {
            for (int i = 0; i < Eq.BANDS_HZ.length; i++) {
                double g = eq.gainsDb().get(i);
                // w=0.7 octave: measured so that ten bands set to the same gain give about that gain (with w=1 the
                // neighbours add up and -12 on every band became -17 dB).
                if (g != 0) {
                    chain.add(String.format(Locale.ROOT, "equalizer=f=%d:t=o:w=0.7:g=%.2f", Eq.BANDS_HZ[i], g));
                    eqBoost |= g > 0;
                }
            }
        }
        Compressor compressor = plan.compressor();
        if (compressor != null) {
            chain.add(switch (compressor.level()) {
                case LIGHT -> "acompressor=threshold=0.125:ratio=2:attack=20:release=250:makeup=1.5";
                case MEDIUM -> "acompressor=threshold=0.089:ratio=4:attack=20:release=250:makeup=2";
                case STRONG -> "acompressor=threshold=0.063:ratio=8:attack=20:release=250:makeup=3";
            });
        }
        Chorus chorus = plan.chorus();
        if (chorus != null) {
            // The chorus lowers the level (measured: 3 to 5 dB) and rings on for about 60 ms: both are put right,
            // so the length stays what the rest of the code expects.
            chain.add(switch (chorus.level()) {
                case LIGHT -> "chorus=0.7:0.9:55:0.4:0.25:2,volume=3.00dB";
                case MEDIUM -> "chorus=0.6:0.9:50|60:0.4|0.32:0.25|0.4:2|2.3,volume=3.00dB";
                case STRONG -> "chorus=0.5:0.9:50|60|40:0.4|0.32|0.3:0.25|0.4|0.3:2|2.3|1.3,volume=5.00dB";
            });
            chain.add("atrim=end=" + seconds(lengthBeforeEcho(plan, afterTrimMs)));
        }
        Echo echo = plan.echo();
        if (echo != null) {
            chain.add(String.format(Locale.ROOT, "aecho=0.8:0.9:%d:%.2f", echo.delayMs(), echo.decay()));
        }
        long resultMs = plan.resultLengthMs(afterTrimMs);
        Fade fade = plan.fade();
        if (fade != null) {
            if (fade.inMs() > 0) {
                chain.add("afade=t=in:st=0:d=" + seconds(fade.inMs()));
            }
            if (fade.outMs() > 0) {
                chain.add("afade=t=out:st=" + seconds(Math.max(0, resultMs - fade.outMs())) + ":d=" + seconds(fade.outMs()));
            }
        }
        Volume volume = plan.volume();
        if (volume != null) {
            chain.add(String.format(Locale.ROOT, "volume=%.2fdB", volume.db()));
        }
        boolean boost = (volume != null && volume.db() > 0) || eqBoost || echo != null
                || compressor != null || chorus != null;
        if (boost && !plan.normalize()) {
            chain.add("alimiter=limit=0.95");   // a boost (volume, eq or the echo adding up) must not clip
        }
        if (plan.normalize()) {
            chain.add("loudnorm=I=-16:TP=-1.5:LRA=11");
        }
        return chain.isEmpty() ? null : String.join(",", chain);
    }

    /**
     * The command that joins {@code sources} (all standard MP3s) into one file. The one encode at the end is the only
     * generation loss; the overlap itself is the crossfade filter, so there is no gap and no click at a join.
     */
    static List<String> buildMerge(String ffmpegPath, List<Path> sources, Path output, int crossfadeMs) {
        List<String> cmd = new ArrayList<>(List.of(ffmpegPath, "-hide_banner", "-nostdin", "-y", "-loglevel", "error"));
        for (Path source : sources) {
            cmd.addAll(List.of("-i", source.toAbsolutePath().toString()));
        }
        cmd.addAll(List.of("-filter_complex", mergeGraph(sources.size(), crossfadeMs), "-map", "[out]", "-vn",
                "-map_metadata", "-1", "-ar", String.valueOf(SAMPLE_RATE), "-ac", String.valueOf(CHANNELS),
                "-c:a", "libmp3lame", "-b:a", BITRATE, output.toAbsolutePath().toString()));
        return List.copyOf(cmd);
    }

    /**
     * The command that plays {@code sources} at the same time. Each input is scaled and delayed, amix adds them with
     * NO division by the input count (so 100% means 100%), and a limiter keeps the sum from clipping.
     */
    static List<String> buildMix(String ffmpegPath, List<Path> sources, List<Double> gains, List<Integer> startsMs,
            Path output) {
        List<String> cmd = new ArrayList<>(List.of(ffmpegPath, "-hide_banner", "-nostdin", "-y", "-loglevel", "error"));
        for (Path source : sources) {
            cmd.addAll(List.of("-i", source.toAbsolutePath().toString()));
        }
        cmd.addAll(List.of("-filter_complex", mixGraph(gains, startsMs), "-map", "[out]", "-vn",
                "-map_metadata", "-1", "-ar", String.valueOf(SAMPLE_RATE), "-ac", String.valueOf(CHANNELS),
                "-c:a", "libmp3lame", "-b:a", BITRATE, output.toAbsolutePath().toString()));
        return List.copyOf(cmd);
    }

    /** One scaled, delayed branch per input, then the sum. Only numbers are written. */
    static String mixGraph(List<Double> gains, List<Integer> startsMs) {
        StringBuilder g = new StringBuilder();
        for (int i = 0; i < gains.size(); i++) {
            g.append("[").append(i).append(":a]volume=").append(String.format(java.util.Locale.ROOT, "%.2f", gains.get(i)))
                    .append(",adelay=").append(startsMs.get(i)).append("|").append(startsMs.get(i)).append("[m").append(i).append("];");
        }
        for (int i = 0; i < gains.size(); i++) {
            g.append("[m").append(i).append("]");
        }
        return g.append("amix=inputs=").append(gains.size()).append(":duration=longest:normalize=0,alimiter=limit=0.95[out]").toString();
    }

    /** The filter graph: a plain join for 0 ms, otherwise one crossfade after another. Only numbers are written. */
    static String mergeGraph(int count, int crossfadeMs) {
        StringBuilder g = new StringBuilder();
        if (crossfadeMs == 0) {
            for (int i = 0; i < count; i++) {
                g.append("[").append(i).append(":a]");
            }
            return g.append("concat=n=").append(count).append(":v=0:a=1[out]").toString();
        }
        String previous = "[0:a]";
        for (int i = 1; i < count; i++) {
            String next = i == count - 1 ? "[out]" : "[x" + i + "]";
            g.append(previous).append("[").append(i).append(":a]acrossfade=d=").append(seconds(crossfadeMs))
                    .append(":c1=tri:c2=tri").append(next);
            if (i < count - 1) {
                g.append(";");
            }
            previous = next;
        }
        return g.toString();
    }

    /** 2500 becomes "2.500". Locale-proof, numbers only. */
    static String seconds(long millis) {
        return String.format(Locale.ROOT, "%d.%03d", millis / 1000, millis % 1000);
    }
}
