package com.split.editing;

/**
 * Removes noise around a voice (also noise that changes, such as wind or a street) with a small neural network. It is
 * made for speech: music comes out damaged, and other people talking are kept as speech.
 */
public record Denoise(Strength level) implements Operation {
}
