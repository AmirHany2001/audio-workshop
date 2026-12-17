package com.split.editing;

/** Bring the loudness to one standard level (-16 LUFS), so clips sound equally loud. No settings. */
public record Normalize() implements Operation {
}
