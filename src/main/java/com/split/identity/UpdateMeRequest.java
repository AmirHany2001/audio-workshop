package com.split.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * What a user may change about themselves. Only the language: there is no role or status field here, so a request
 * that contains them changes nothing (mass assignment is impossible by construction).
 */
public record UpdateMeRequest(
        @NotBlank(message = "validation.required")
        @Pattern(regexp = "ar|en", message = "validation.invalid")
        String preferredLanguage) {
}
