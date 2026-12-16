package com.split.media;

/** What ffprobe found. Numbers are -1 when the file does not say. */
public record MediaInfo(boolean hasAudio, long durationMs, String codec, int sampleRate, int channels,
        long bitrate, String formatName) {
}
