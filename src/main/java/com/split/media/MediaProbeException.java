package com.split.media;

/** The file is not valid media, or ffprobe could not be run. {@code notInstalled} separates our fault from theirs. */
public class MediaProbeException extends RuntimeException {

    private final boolean notInstalled;

    public MediaProbeException(String message, boolean notInstalled, Throwable cause) {
        super(message, cause);
        this.notInstalled = notInstalled;
    }

    public MediaProbeException(String message) {
        this(message, false, null);
    }

    /** True when the program itself is missing: a server problem, not a bad upload. */
    public boolean isNotInstalled() {
        return notInstalled;
    }
}
