package com.split.voiceover;

import java.time.Instant;
import java.util.UUID;

/** One voiceover as the API shows it. The text is never sent back. {@code clipId} is set when it is done. */
public record VoiceoverView(UUID id, String state, String errorCode, int chars, String voice, UUID clipId,
        Instant createdAt) {
}
