package com.split.clip;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the clip feature. The codes are part of the API contract: never reword them. */
public enum ClipErrorCode implements ErrorCode {

    /** Too many clips or too many bytes for this account (counting the space reserved by uploads in progress). */
    QUOTA_EXCEEDED(HttpStatus.CONFLICT, "error.quotaExceeded"),
    /** The request has no Content-Length (the size cannot be checked before reading), or the file is over the limit. */
    UPLOAD_LENGTH_REQUIRED(HttpStatus.LENGTH_REQUIRED, "error.uploadLengthRequired"),
    UPLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "error.uploadTooLarge"),
    UPLOAD_MISSING_FILE(HttpStatus.BAD_REQUEST, "error.uploadMissingFile"),
    /** Wrong extension, content that does not match it, or a file that is not readable media. */
    UPLOAD_TYPE_UNSUPPORTED(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "error.uploadTypeUnsupported"),
    UPLOAD_NO_AUDIO(HttpStatus.UNPROCESSABLE_CONTENT, "error.uploadNoAudio"),
    UPLOAD_TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT, "error.uploadTooLong"),
    /** Not found, and also "belongs to someone else": the two look the same so ids cannot be probed. */
    CLIP_NOT_FOUND(HttpStatus.NOT_FOUND, "error.clipNotFound"),
    /** The clip exists but has no result yet (still uploading, queued, processing, or failed). */
    CLIP_NOT_READY(HttpStatus.CONFLICT, "error.clipNotReady"),
    /** Deleting now would race with work in progress on the clip. */
    CLIP_BUSY(HttpStatus.CONFLICT, "error.clipBusy"),
    /** A new title that is empty (after trimming) or longer than 200 characters. */
    CLIP_INVALID_TITLE(HttpStatus.UNPROCESSABLE_CONTENT, "error.clipInvalidTitle");

    private final HttpStatus status;
    private final String messageKey;

    ClipErrorCode(HttpStatus status, String messageKey) {
        this.status = status;
        this.messageKey = messageKey;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String messageKey() {
        return messageKey;
    }
}
