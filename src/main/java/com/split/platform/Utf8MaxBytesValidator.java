package com.split.platform;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.nio.charset.StandardCharsets;

class Utf8MaxBytesValidator implements ConstraintValidator<Utf8MaxBytes, String> {

    private int maxBytes;

    @Override
    public void initialize(Utf8MaxBytes annotation) {
        this.maxBytes = annotation.value();
    }

    /** A null value is valid here; use @NotBlank to require a value. */
    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || value.getBytes(StandardCharsets.UTF_8).length <= maxBytes;
    }
}
