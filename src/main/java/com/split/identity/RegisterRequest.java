package com.split.identity;

import com.split.platform.PasswordComplexity;
import com.split.platform.Utf8MaxBytes;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of POST /api/v1/auth/register. The annotation messages are keys from messages.properties.
 * The language is not part of the body: it comes from the request (Accept-Language).
 */
public record RegisterRequest(
        @NotBlank(message = "validation.required")
        @Email(message = "validation.email")
        @Size(max = 254, message = "validation.max-length")
        String email,

        @NotBlank(message = "validation.required")
        @Size(min = 10, message = "validation.min-length")
        @Utf8MaxBytes(value = 72, message = "validation.password-too-long")
        @Pattern(regexp = "^[\\x20-\\x7E]*$", message = "validation.password-english")
        @PasswordComplexity
        String password,

        @Size(max = 100, message = "validation.max-length")
        String inviteCode,

        @AssertTrue(message = "validation.consent-required")
        boolean acceptTerms) {

    /** The default record toString prints every field. This one keeps secrets and the email out of logs. */
    @Override
    public String toString() {
        return "RegisterRequest[email=***, password=***, inviteCode=***, acceptTerms=" + acceptTerms + "]";
    }
}
