package com.split.editing;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * The body of POST /clips/mix: the things to play together, each a saved clip ({@code clipId}) or a ready-made sound
 * ({@code soundId}), exactly one of the two. {@code gain} is 1.0 for the clip's own level (0 to 2);
 * {@code startMs} is where it begins inside the result (0 if left out).
 */
public record MixRequest(@NotNull @Size(max = 100) List<@NotNull Input> inputs, @Size(max = 1000) String title) {

    public record Input(UUID clipId, UUID soundId, Double gain, Integer startMs) {
    }
}
