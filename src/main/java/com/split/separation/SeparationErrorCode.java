package com.split.separation;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the separation feature. The codes are part of the API contract: never reword them. */
public enum SeparationErrorCode implements ErrorCode {
    /** No worker is configured, or the storage cannot hand out temporary URLs. */
    SEPARATION_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "error.separationUnavailable"),
    /** The clip is longer than a separation may be. */
    SEPARATION_TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT, "error.separationTooLong"),
    /** This person already has a separation waiting or running. */
    SEPARATION_ACTIVE(HttpStatus.CONFLICT, "error.separationActive"),
    /** Too many separations in the last 24 hours. */
    SEPARATION_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "error.separationDailyLimit"),
    /** No such separation or stem for this person, or it has expired. */
    SEPARATION_NOT_FOUND(HttpStatus.NOT_FOUND, "error.separationNotFound"),
    /** That stem is already one of the person's clips. */
    STEM_ALREADY_SAVED(HttpStatus.CONFLICT, "error.stemAlreadySaved");

    private final HttpStatus status;
    private final String messageKey;

    SeparationErrorCode(HttpStatus status, String messageKey) {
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
