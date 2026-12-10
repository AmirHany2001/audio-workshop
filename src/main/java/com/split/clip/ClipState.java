package com.split.clip;

import java.util.List;

/** Where a clip is in its life. The database allows exactly these values (CHECK on clips.state). */
public enum ClipState {
    PENDING_UPLOAD,
    UPLOADED,
    QUEUED,
    PROCESSING,
    DONE,
    FAILED,
    EXPIRED,
    DELETED;

    /** These states hold no storage for the user, so they do not count against the quota. */
    public static List<ClipState> freeOfQuota() {
        return List.of(FAILED, EXPIRED, DELETED);
    }
}
