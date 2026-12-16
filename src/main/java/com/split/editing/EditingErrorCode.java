package com.split.editing;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the editing feature. The codes are part of the API contract: never reword them. */
public enum EditingErrorCode implements ErrorCode {
    /** The clip already has a job waiting or running (a double submit). */
    JOB_ALREADY_ACTIVE(HttpStatus.CONFLICT, "error.jobAlreadyActive");

    private final HttpStatus status;
    private final String messageKey;

    EditingErrorCode(HttpStatus status, String messageKey) {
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
