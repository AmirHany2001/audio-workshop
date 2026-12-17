package com.split.user;

public enum UserStatus {
    ACTIVE, SUSPENDED,
    /** Closed because the owner asked to delete the account; its data is being removed (S1-25). */
    DELETING
}
