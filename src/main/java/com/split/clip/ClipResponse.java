package com.split.clip;

import java.time.Instant;
import java.util.UUID;

/** What the API shows about a clip. No owner and no storage keys: those are internal. */
public record ClipResponse(UUID id, String title, ClipState state, String errorCode, Integer sourceDurationMs,
        Long sourceSizeBytes, Integer outputDurationMs, Long outputSizeBytes, Instant createdAt, Instant doneAt,
        Instant expiresAt) {

    public static ClipResponse of(Clip clip) {
        return new ClipResponse(clip.getId(), clip.getTitle(), clip.getState(), clip.getErrorCode(),
                clip.getSourceDurationMs(), clip.getSourceSizeBytes(), clip.getOutputDurationMs(),
                clip.getOutputSizeBytes(), clip.getCreatedAt(), clip.getDoneAt(), clip.getExpiresAt());
    }
}
