package com.split.editing;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * The body of POST /clips/merge: the clips to join, in order, and how long they overlap. {@code crossfadeMs} may be
 * left out (2 seconds is used); 0 joins them with no overlap.
 */
public record MergeRequest(@NotNull @Size(max = 100) List<@NotNull UUID> clipIds, Integer crossfadeMs, @jakarta.validation.constraints.Size(max = 1000) String title) {
}
