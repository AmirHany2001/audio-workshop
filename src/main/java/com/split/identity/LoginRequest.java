package com.split.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of POST /api/v1/auth/login. It checks only that the fields are present and not huge. Password rules
 * (length, bytes) are not repeated here, so a login error never tells an attacker what the rules are.
 */
public record LoginRequest(
        @NotBlank(message = "validation.required")
        @Size(max = 254, message = "validation.max-length")
        String email,

        @NotBlank(message = "validation.required")
        @Size(max = 200, message = "validation.max-length")
        String password) {

    @Override
    public String toString() {
        return "LoginRequest[email=***, password=***]";
    }
}
