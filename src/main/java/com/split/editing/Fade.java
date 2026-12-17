package com.split.editing;

/** Fade in over the first {@code inMs} and fade out over the last {@code outMs} of the result (0 = no fade there). */
public record Fade(long inMs, long outMs) implements Operation {
}
