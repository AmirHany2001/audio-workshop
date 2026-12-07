package com.split.identity;

/** A signed access token and how long it lives. */
public record AccessToken(String value, long expiresInSeconds) {

    /** The token is a credential: keep it out of logs. */
    @Override
    public String toString() {
        return "AccessToken[value=***, expiresInSeconds=" + expiresInSeconds + "]";
    }
}
