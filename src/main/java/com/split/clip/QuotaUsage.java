package com.split.clip;

/** What a user occupies now: how many clips and how many bytes count against the quota. */
public record QuotaUsage(long clips, long bytes) {
}
