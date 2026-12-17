package com.split.editing;

/** Louder (positive) or quieter (negative) by {@code db} decibels. */
public record Volume(double db) implements Operation {

    public static final double MIN_DB = -40;
    public static final double MAX_DB = 20;
}
