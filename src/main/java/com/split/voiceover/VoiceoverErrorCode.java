package com.split.voiceover;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the voiceover feature. The codes are part of the API contract: never reword them. */
public enum VoiceoverErrorCode implements ErrorCode {
    /** No API key is configured. */
    VOICEOVER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "error.voiceoverUnavailable"),
    /** Empty, or longer than one request may be. */
    VOICEOVER_TEXT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "error.voiceoverText"),
    /** This person already has a voiceover being made. */
    VOICEOVER_ACTIVE(HttpStatus.CONFLICT, "error.voiceoverActive"),
    /** This text would pass the person's characters for 24 hours. */
    VOICEOVER_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "error.voiceoverDailyLimit"),
    /** Too many voice samples in the last 24 hours. */
    VOICEOVER_PREVIEW_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "error.voiceoverPreviewLimit"),
    /** The speech service could not make the sample now. */
    VOICEOVER_PREVIEW_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "error.voiceoverPreviewFailed");

    private final HttpStatus status;
    private final String messageKey;

    VoiceoverErrorCode(HttpStatus status, String messageKey) {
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
