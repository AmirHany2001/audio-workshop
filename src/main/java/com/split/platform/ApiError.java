package com.split.platform;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The one JSON shape for every error. fieldErrors is left out when empty. */
public record ApiError(
        String code,
        String message,
        String requestId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FieldError> fieldErrors) {

    /** One invalid field. The rejected value is never included (it may be a password). */
    public record FieldError(String field, String code, String message) {
    }
}
