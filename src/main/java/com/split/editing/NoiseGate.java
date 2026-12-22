package com.split.editing;

/** Silences what is quieter than a threshold, so hiss in the pauses goes away. It does not clean noise under speech. */
public record NoiseGate(Strength level) implements Operation {
}
