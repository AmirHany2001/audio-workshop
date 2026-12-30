package com.split.melody;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the melody feature. The codes are part of the API contract: never reword them. */
public enum MelodyErrorCode implements ErrorCode {
    /** No API key is configured. */
    MELODY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "error.melodyUnavailable"),
    /** Empty lyrics, or longer than one request may be. */
    MELODY_TEXT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "error.melodyText"),
    /** This person already has a melody being made. */
    MELODY_ACTIVE(HttpStatus.CONFLICT, "error.melodyActive"),
    /** Too many melodies in the last 24 hours. */
    MELODY_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "error.melodyDailyLimit");

    private final HttpStatus status;
    private final String messageKey;

    MelodyErrorCode(HttpStatus status, String messageKey) {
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
