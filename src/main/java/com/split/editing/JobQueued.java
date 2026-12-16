package com.split.editing;

/**
 * "A job was added." Published inside the transaction that adds it, but listeners annotated with
 * {@code @TransactionalEventListener(AFTER_COMMIT)} only hear it once the job is really saved. The poller that
 * starts the work listens for it (S1-17), so nothing has to ask the database every few seconds.
 */
public record JobQueued(Long jobId) {
}
