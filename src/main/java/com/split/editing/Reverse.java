package com.split.editing;

/** Play the clip backwards. No settings. FFmpeg holds the whole clip in memory for this, so the length is capped. */
public record Reverse() implements Operation {
}
