package com.split.editing;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the editing feature. The codes are part of the API contract: never reword them. */
public enum EditingErrorCode implements ErrorCode {
    /** The clip already has a job waiting or running (a double submit). */
    JOB_ALREADY_ACTIVE(HttpStatus.CONFLICT, "error.jobAlreadyActive"),
    /** More operations than the configured maximum. */
    EDIT_TOO_MANY_OPERATIONS(HttpStatus.UNPROCESSABLE_CONTENT, "error.editTooManyOperations"),
    /** The same kind of operation twice in one request (its meaning would be unclear). */
    EDIT_DUPLICATE_OPERATION(HttpStatus.UNPROCESSABLE_CONTENT, "error.editDuplicateOperation"),
    /** Start before 0, start not before end, or end past the length of the clip. */
    EDIT_INVALID_RANGE(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidRange"),
    /** The result would be shorter than the minimum. */
    EDIT_TOO_SHORT(HttpStatus.UNPROCESSABLE_CONTENT, "error.editTooShort"),
    /** Speed outside 0.5 to 2.0, or not a number. */
    EDIT_INVALID_SPEED(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidSpeed"),
    /** A negative fade, both fades zero, or fades longer than the result. */
    EDIT_INVALID_FADE(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidFade"),
    /** Volume change outside -40 to +20 dB, or not a number. */
    EDIT_INVALID_VOLUME(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidVolume"),
    /** Pitch change outside -12 to +12 semitones, or zero (nothing to do). */
    EDIT_INVALID_PITCH(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidPitch"),
    /** Loop count outside 2 to 10. */
    EDIT_INVALID_LOOP(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidLoop"),
    /** Not ten gains, a gain outside -12 to +12 dB, or all gains zero. */
    EDIT_INVALID_EQ(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidEq"),
    /** Echo delay outside 50 to 1000 ms or decay outside 0.1 to 0.9. */
    EDIT_INVALID_ECHO(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidEcho"),
    /** A ready-made effect without its strength. */
    EDIT_INVALID_STRENGTH(HttpStatus.UNPROCESSABLE_CONTENT, "error.editInvalidStrength"),
    /** Reverse or loop on audio longer than the limit (FFmpeg keeps the audio in memory for them). */
    EDIT_TOO_LONG_FOR_EFFECT(HttpStatus.UNPROCESSABLE_CONTENT, "error.editTooLongForEffect"),
    /** A merge needs 2 to 10 clips. */
    MERGE_INVALID_INPUTS(HttpStatus.UNPROCESSABLE_CONTENT, "error.mergeInvalidInputs"),
    /** The crossfade is not from 0 to 5000 ms. */
    MERGE_INVALID_CROSSFADE(HttpStatus.UNPROCESSABLE_CONTENT, "error.mergeInvalidCrossfade"),
    /** A clip is shorter than twice the crossfade, so the overlap would eat all of it. */
    MERGE_CLIP_TOO_SHORT_FOR_CROSSFADE(HttpStatus.UNPROCESSABLE_CONTENT, "error.mergeClipTooShortForCrossfade"),
    /** The merged result would be longer than the limit. */
    MERGE_TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT, "error.mergeTooLong"),
    /** A mix needs 2 to 10 inputs, each with a gain from 0 to 2 and a start from 0. */
    MIX_INVALID_INPUTS(HttpStatus.UNPROCESSABLE_CONTENT, "error.mixInvalidInputs"),
    /** The mixed result would be longer than the limit. */
    MIX_TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT, "error.mixTooLong");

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
