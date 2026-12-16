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
        List<String> cmd = new ArrayList<>(List.of(ffmpegPath, "-hide_banner", "-nostdin", "-y", "-loglevel", "error"));
        if (copy) {
            if (trim == null) {
                throw new IllegalArgumentException("copy mode needs a trim");
            }
            // Cut by the container: seek before the input, then take the duration. Every MP3 frame is a seek point.
            cmd.addAll(List.of("-ss", seconds(trim.startMs()), "-i", source.toAbsolutePath().toString(),
                    "-t", seconds(trim.endMs() - trim.startMs()),
                    "-vn", "-map", "0:a:0", "-map_metadata", "-1", "-c:a", "copy"));
        } else {
            cmd.addAll(List.of("-i", source.toAbsolutePath().toString()));
            if (trim != null) {
                // After the input: FFmpeg decodes up to the start, so the cut is exact (we encode anyway).
                cmd.addAll(List.of("-ss", seconds(trim.startMs()), "-t", seconds(trim.endMs() - trim.startMs())));
            }
            cmd.addAll(List.of("-vn", "-map", "0:a:0", "-map_metadata", "-1", "-ar", String.valueOf(SAMPLE_RATE),
                    "-ac", String.valueOf(CHANNELS), "-c:a", "libmp3lame", "-b:a", BITRATE));
        }
        cmd.add(output.toAbsolutePath().toString());
        return List.copyOf(cmd);
    }

    /** 2500 becomes "2.500". Locale-proof, numbers only. */
    static String seconds(long millis) {
        return String.format(Locale.ROOT, "%d.%03d", millis / 1000, millis % 1000);
    }
}
