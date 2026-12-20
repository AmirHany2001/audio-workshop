package com.split.identity;

import com.split.platform.PasswordComplexity;
import com.split.platform.Utf8MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of POST /api/v1/me/password. The new password follows the same rules as at sign-up; the current one is only
 * compared, so it has no rule of its own beyond "not blank" and a size cap.
 */
public record ChangePasswordRequest(
        @NotBlank(message = "validation.required")
        @Size(max = 200, message = "validation.max-length")
        String currentPassword,

        @NotBlank(message = "validation.required")
        @Size(min = 10, message = "validation.min-length")
        @Utf8MaxBytes(value = 72, message = "validation.password-too-long")
        @Pattern(regexp = "^[\\x20-\\x7E]*$", message = "validation.password-english")
        @PasswordComplexity
        String newPassword) {

    /** Both fields are secrets: keep them out of any accidental log line. */
    @Override
    public String toString() {
        return "ChangePasswordRequest[currentPassword=***, newPassword=***]";
    }
}
