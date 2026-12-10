package com.split.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token comes in the body (not the URL), so it does not land in access logs. toString hides it. */
public record VerifyEmailRequest(
        @NotBlank(message = "validation.required")
        @Size(max = 200, message = "validation.max-length")
        String token) {

    @Override
    public String toString() {
        return "VerifyEmailRequest[token=***]";
    }
}
