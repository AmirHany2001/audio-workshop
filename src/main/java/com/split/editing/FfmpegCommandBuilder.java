package com.split.editing;

import java.nio.file.Path;
import java.util.List;

/**
 * Builds the FFmpeg argument list. Pure: it runs nothing, so a plain unit test can check it. Only numbers fixed here
 * and server-made paths go in. No text from a user (title, file name) ever reaches the list, so nothing a user types can
 * become an FFmpeg option. One argument per list entry, never a shell string.
 */
final class FfmpegCommandBuilder {

    static final int SAMPLE_RATE = 44100;
    static final int CHANNELS = 2;
    static final String BITRATE = "192k";

    private FfmpegCommandBuilder() {
    }

    /** Convert-only: first audio stream, no video, no metadata, standard MP3. */
    static List<String> convert(String ffmpegPath, Path source, Path output) {
        return List.of(
                ffmpegPath,
                "-hide_banner", "-nostdin", "-y",
                "-loglevel", "error",
                "-i", source.toAbsolutePath().toString(),
                "-vn",                      // drop any video
                "-map", "0:a:0",            // the first audio stream only
                "-map_metadata", "-1",      // no tags, no title, no encoder text from the source
                "-ar", String.valueOf(SAMPLE_RATE),
                "-ac", String.valueOf(CHANNELS),
                "-c:a", "libmp3lame",
                "-b:a", BITRATE,
                output.toAbsolutePath().toString());
    }
}
