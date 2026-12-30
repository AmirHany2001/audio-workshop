package com.split.melody;

import java.util.UUID;

/** Published when a melody row is written; handled after the commit. */
record MelodyQueued(UUID id) {
}
