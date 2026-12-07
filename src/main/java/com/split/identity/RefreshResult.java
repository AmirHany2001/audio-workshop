package com.split.identity;

/**
 * Outcome of a refresh attempt. It is a result object and not an exception on purpose: when theft is detected
 * the service must revoke the whole family AND commit that change. An exception would roll the transaction back
 * and the revoke would be lost. The controller turns a Rejected result into the 401 after the commit.
 */
public sealed interface RefreshResult {

    record Rotated(AccessToken accessToken, IssuedRefresh refresh) implements RefreshResult {
    }

    record Rejected(Reason reason) implements RefreshResult {
    }

    enum Reason {
        /** Unknown, expired, revoked or logged-out token, or a suspended user. */
        INVALID,
        /** A token that was already exchanged was presented again after the grace window. */
        REUSED
    }
}
