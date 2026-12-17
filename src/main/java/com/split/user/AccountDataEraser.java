package com.split.user;

/**
 * Something that holds data about a user OUTSIDE the users table's cascade (today: audio files in storage). The
 * account deletion calls every implementation before it removes the user row, so the keys of the files are still
 * known. 'user' defines this interface and the features implement it, so 'user' never has to know them
 * (dependency inversion).
 */
public interface AccountDataEraser {

    /**
     * Removes everything this feature keeps outside the database for the user. Must be safe to call again after a
     * partial failure (an object that is already gone is not an error). Throws when something could not be removed,
     * so the account row is kept and the deletion is retried.
     */
    void erase(long userId);
}
