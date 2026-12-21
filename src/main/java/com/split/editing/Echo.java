package com.split.editing;

/** Add an echo: the sound comes back after {@code delayMs}, each time {@code decay} times as loud (0.1 to 0.9). */
public record Echo(int delayMs, double decay) implements Operation {

    public static final int MIN_DELAY_MS = 50;
    public static final int MAX_DELAY_MS = 1000;
    public static final double MIN_DECAY = 0.1;
    public static final double MAX_DECAY = 0.9;
}
