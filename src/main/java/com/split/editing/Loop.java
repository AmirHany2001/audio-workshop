package com.split.editing;

/** Play the clip {@code times} times in a row (2 means once more than the original). */
public record Loop(int times) implements Operation {

    public static final int MIN = 2;
    public static final int MAX = 10;
}
