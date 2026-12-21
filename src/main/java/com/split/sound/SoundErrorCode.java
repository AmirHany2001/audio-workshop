package com.split.sound;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the sound library. The codes are part of the API contract: never reword them. */
public enum SoundErrorCode implements ErrorCode {
    /** No such sound, or it is not offered any more. */
    SOUND_NOT_FOUND(HttpStatus.NOT_FOUND, "error.soundNotFound");

    private final HttpStatus status;
    private final String messageKey;

    SoundErrorCode(HttpStatus status, String messageKey) {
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
