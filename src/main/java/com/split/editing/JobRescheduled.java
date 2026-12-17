package com.split.editing;

import java.time.Instant;

/** A failed job was put back to wait until {@code runAfter}: the runner must wake up then, not at its slow poll. */
public record JobRescheduled(Instant runAfter) {
}
