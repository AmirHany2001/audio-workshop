package com.split.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What the user types to confirm the deletion: the current password for an account that has one, otherwise the
 * e-mail address of the account (the page shows it ready to copy). Never logged.
 */
public record DeleteAccountRequest(
        @NotBlank(message = "validation.required")
        @Size(max = 320, message = "validation.invalid")
        String confirmation) {

    /** The confirmation is a secret for a password account: keep it out of any accidental toString. */
    @Override
    public String toString() {
        return "DeleteAccountRequest[confirmation=***]";
    }
}
