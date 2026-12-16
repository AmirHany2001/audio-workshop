package com.split.editing;

/** Keep the part from {@code startMs} to {@code endMs} (milliseconds from the start of the clip). */
public record Trim(long startMs, long endMs) implements Operation {
}
