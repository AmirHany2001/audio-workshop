package com.split.separation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the API says about one separation. Storage keys and the worker's job id stay inside. */
public record SeparationView(UUID id, UUID clipId, String mode, String state, String errorCode, Instant createdAt,
        Instant expiresAt, List<Stem> stems) {

    public record Stem(String name, long sizeBytes, int durationMs, boolean saved) {
    }
}
