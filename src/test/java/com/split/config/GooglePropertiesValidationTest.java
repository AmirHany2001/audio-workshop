package com.split.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class GooglePropertiesValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static AppProperties.Google google(String id, String secret) {
        return new AppProperties.Google(id, secret, "https://app.example.test");
    }

    @Test
    void aClientIdWithoutASecretIsRejected() {
        assertThat(validator.validate(google("id", null))).isNotEmpty();
        assertThat(validator.validate(google("id", " "))).isNotEmpty();
    }

    @Test
    void offAndFullyConfiguredAreAccepted() {
        assertThat(google("", "").enabled()).isFalse();
        assertThat(validator.validate(google("", ""))).isEmpty();
        assertThat(validator.validate(google(null, null))).isEmpty();
        assertThat(google("id", "secret").enabled()).isTrue();
        assertThat(validator.validate(google("id", "secret"))).isEmpty();
    }

    @Test
    void toStringDoesNotPrintTheSecret() {
        assertThat(google("id", "very-secret-value").toString()).doesNotContain("very-secret");
    }
}
