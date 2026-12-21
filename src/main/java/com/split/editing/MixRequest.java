package com.split.editing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * The body of POST /clips/mix: the clips to play together. {@code gain} is 1.0 for the clip's own level (0 to 2);
 * {@code startMs} is where it begins inside the result (0 if left out).
 */
public record MixRequest(@NotNull @Size(max = 100) List<@NotNull @Valid Input> inputs) {

    public record Input(@NotNull UUID clipId, Double gain, Integer startMs) {
    }
}
