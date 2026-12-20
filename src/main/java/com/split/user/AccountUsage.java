package com.split.user;

/** How much a person keeps: the number of clips and the bytes they count against the quota. Counts only, never titles. */
public record AccountUsage(int clips, long bytes) {

    public static final AccountUsage NONE = new AccountUsage(0, 0);
}
