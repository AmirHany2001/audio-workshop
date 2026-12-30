package com.split.separation;

import java.net.URI;
import java.util.Map;

/** The other machine that runs the model. It only ever gets temporary URLs, never our keys. */
public interface SeparationWorker {

    boolean isConfigured();

    /** Starts a job and returns the worker's id for it. */
    String submit(SeparationMode mode, URI input, Map<String, URI> outputs);

    Progress poll(String jobId);

    record Stem(long bytes, int durationMs) {
    }

    /** status is RUNNING, DONE (with stems) or FAILED (with an error code). */
    record Progress(String status, Map<String, Stem> stems, String error) {
    }

    /** The worker could not be asked. Carries no URL and no token. */
    class WorkerException extends RuntimeException {
        public WorkerException(String message) {
            super(message);
        }
    }
}
