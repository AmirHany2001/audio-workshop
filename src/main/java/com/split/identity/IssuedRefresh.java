package com.split.identity;

import java.time.Duration;

/**
 * A freshly issued refresh token (the raw value, shown once), how long it lives, and whether the cookie should
 * outlive the browser (persistent) or die with it (a session login).
 */
public record IssuedRefresh(String value, Duration maxAge, boolean persistent) {

    /** A persistent token (the first behaviour, kept so older callers and tests read the same). */
    public IssuedRefresh(String value, Duration maxAge) {
        this(value, maxAge, true);
    }

    @Override
    public String toString() {
        return "IssuedRefresh[value=***, maxAge=" + maxAge + ", persistent=" + persistent + "]";
    }
}
