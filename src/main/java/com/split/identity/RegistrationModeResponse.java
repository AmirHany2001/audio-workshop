package com.split.identity;

/** What the sign-up page needs to know: whether to ask for an invite code. Nothing else about the settings. */
public record RegistrationModeResponse(RegistrationMode mode) {
}
