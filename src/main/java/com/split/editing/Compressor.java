package com.split.editing;

/** Brings loud and quiet parts closer together, then raises the whole. */
public record Compressor(Strength level) implements Operation {
}
