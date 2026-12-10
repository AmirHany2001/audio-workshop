package com.split.identity;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/** The second step of a first Google sign-in. The identity itself is in the signed cookie, not in this body. */
public record GoogleInviteRequest(
        @Size(max = 100, message = "validation.max-length")
        String inviteCode,

        @AssertTrue(message = "validation.consent-required")
        boolean acceptTerms) {

    @Override
    public String toString() {
        return "GoogleInviteRequest[inviteCode=***, acceptTerms=" + acceptTerms + "]";
    }
}
