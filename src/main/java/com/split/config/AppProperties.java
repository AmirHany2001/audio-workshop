package com.split.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Settings under the "app" prefix. The app refuses to start if a value is missing or invalid. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Min(1) int maxClips, @Valid Legal legal, @Valid Security security) {

    /** Versions of the documents a user accepts at registration. Change a value when a document changes. */
    public record Legal(@NotBlank String termsVersion, @NotBlank String privacyVersion) {
    }

    /** bcryptStrength is the BCrypt cost: each +1 doubles the time of one password check. */
    public record Security(@Min(4) @Max(15) int bcryptStrength) {
    }
}
