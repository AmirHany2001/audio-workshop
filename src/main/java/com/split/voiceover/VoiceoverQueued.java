package com.split.voiceover;

import java.util.UUID;

/** Published when a voiceover row is written; handled after the commit. */
record VoiceoverQueued(UUID id) {
}
