package com.split.clip;

/** The limits that apply to one account right now. */
record EffectiveLimits(long maxClips, long maxBytes, long maxOutputBytes) {
}
