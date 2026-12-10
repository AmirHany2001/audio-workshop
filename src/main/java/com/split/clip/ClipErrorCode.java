package com.split.clip;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the clip feature. The codes are part of the API contract: never reword them. */
public enum ClipErrorCode implements ErrorCode {

    /** Too many clips or too many bytes for this account (counting the space reserved by uploads in progress). */
    QUOTA_EXCEEDED(HttpStatus.CONFLICT, "error.quotaExceeded");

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
