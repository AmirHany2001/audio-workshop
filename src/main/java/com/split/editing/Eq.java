package com.split.editing;

import java.util.List;

/**
 * A ten band graphic equaliser: one gain in decibels for each of the centre frequencies in {@link #BANDS_HZ}, from the
 * lowest to the highest. 0 leaves a band alone.
 */
public record Eq(List<Double> gainsDb) implements Operation {

    public static final int[] BANDS_HZ = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    public static final double MIN_DB = -12;
    public static final double MAX_DB = 12;
}
