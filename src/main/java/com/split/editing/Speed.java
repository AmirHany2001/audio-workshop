package com.split.editing;

/** Play faster or slower without changing the pitch. 0.5 is half speed, 2.0 is double. */
public record Speed(double factor) implements Operation {

    public static final double MIN = 0.5;
    public static final double MAX = 2.0;
}
