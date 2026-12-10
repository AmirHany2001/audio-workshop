package com.split.identity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResendVerificationRequest(
        @NotBlank(message = "validation.required")
        @Email(message = "validation.email")
        @Size(max = 254, message = "validation.max-length")
        String email) {

    @Override
    public String toString() {
        return "ResendVerificationRequest[email=***]";
    }
}
