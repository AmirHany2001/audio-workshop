package com.split.clip;

import java.util.UUID;

/**
 * "A file arrived and became a clip." Published inside the transaction that records the upload, so whoever prepares the
 * clip does it in the same step: there is never an uploaded clip that nobody was asked to prepare.
 */
public record ClipUploaded(Long ownerId, UUID clipId) {
}
