package com.split.editing;

/** Where a job is. The database allows exactly these values (CHECK on edit_jobs.state). */
public enum EditJobState {
    QUEUED, PROCESSING, DONE, FAILED, CANCELLED
}
