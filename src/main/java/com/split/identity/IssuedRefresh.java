package com.split.identity;

import java.time.Duration;

/** A freshly issued refresh token (the raw value, shown once) and how long the cookie should live. */
public record IssuedRefresh(String value, Duration maxAge) {

    @Override
    public String toString() {
        return "IssuedRefresh[value=***, maxAge=" + maxAge + "]";
    }
}
