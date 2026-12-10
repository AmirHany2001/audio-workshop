package com.split.clip;

/** The business limits as stored in app_settings (the defaults for every account). */
record Limits(long maxClipsPerUser, long maxBytesPerUser, long maxOutputBytes, long maxUploadBytes,
        long maxUploadSeconds) {
}
