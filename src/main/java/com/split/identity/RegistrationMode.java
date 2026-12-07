package com.split.identity;

/** Who may register. The value lives in app_settings (key registration_mode) so it can change without a release. */
public enum RegistrationMode {
    /** Anyone. Used briefly to create the first admin. */
    OPEN,
    /** Only with a valid invite code. The normal mode. */
    INVITE_ONLY,
    /** Nobody. */
    CLOSED
}
