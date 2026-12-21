package com.split.editing;

/** Raise (positive) or lower (negative) the pitch by whole semitones without changing the speed. 12 is one octave. */
public record Pitch(int semitones) implements Operation {

    public static final int MIN = -12;
    public static final int MAX = 12;
}
