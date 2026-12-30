package com.split.melody;

import java.time.Instant;
import java.util.UUID;

/**
 * One melody as the API shows it. The lyrics are never sent back. The choices are what was asked for while waiting and
 * what was really used once done; {@code clipId} is set when it is done.
 */
public record MelodyView(UUID id, String state, String errorCode, Choices choices, UUID clipId, Instant createdAt) {
}
