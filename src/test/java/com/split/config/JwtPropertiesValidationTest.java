package com.split.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

/** The app must refuse to start with a missing or short signing secret (HS256 needs at least 32 bytes). */
class JwtPropertiesValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private AppProperties.Jwt jwt(String secret) {
        return new AppProperties.Jwt(secret, "issuer", "audience", 15);
    }

    @Test
    void shortOrBlankSecretIsRejected() {
        assertThat(validator.validate(jwt("too-short"))).isNotEmpty();
        assertThat(validator.validate(jwt(""))).isNotEmpty();
        assertThat(validator.validate(jwt(null))).isNotEmpty();
    }

    @Test
    void longEnoughSecretIsAccepted() {
        assertThat(validator.validate(jwt("x".repeat(32)))).isEmpty();
    }

    @Test
    void toStringDoesNotPrintTheSecret() {
        assertThat(jwt("super-secret-value-that-is-long-enough-123").toString()).doesNotContain("super-secret");
    }
}
