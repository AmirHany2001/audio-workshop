package com.split.user;

public enum UserStatus {
    ACTIVE, SUSPENDED,
    /** Closed because the owner asked to delete the account; its data is being removed (S1-25). */
    DELETING,
    /** Closed by the administrator until he lifts it; the e-mail is also in banned_emails (S1-30). */
    BANNED
}
