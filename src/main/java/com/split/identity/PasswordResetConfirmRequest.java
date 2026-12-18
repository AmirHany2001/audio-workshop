package com.split.identity;

import com.split.platform.PasswordComplexity;
import com.split.platform.Utf8MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Same password rules as registration. Validation runs BEFORE the token is used, so a weak password burns nothing. */
public record PasswordResetConfirmRequest(
        @NotBlank(message = "validation.required")
        @Size(max = 200, message = "validation.max-length")
        String token,

        @NotBlank(message = "validation.required")
        @Size(min = 10, message = "validation.min-length")
        @Utf8MaxBytes(value = 72, message = "validation.password-too-long")
        @Pattern(regexp = "^[\\x20-\\x7E]*$", message = "validation.password-english")
        @PasswordComplexity
        String newPassword) {

    @Override
    public String toString() {
        return "PasswordResetConfirmRequest[token=***, newPassword=***]";
    }
}
