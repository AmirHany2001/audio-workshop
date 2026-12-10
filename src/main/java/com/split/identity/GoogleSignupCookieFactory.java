package com.split.identity;

import com.split.config.AppProperties;
import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** The pending-signup cookie: HttpOnly (scripts cannot read it), 10 minutes, sent only to /api/v1/auth/google. */
@Component
class GoogleSignupCookieFactory {

    static final String NAME = "aw_gsignup";
    private static final String PATH = "/api/v1/auth/google";

    private final boolean secure;

    GoogleSignupCookieFactory(AppProperties properties) {
        this.secure = properties.refresh().cookieSecure();
    }

    String issue(String tokenValue) {
        return base(tokenValue, GoogleSignupTokens.LIFETIME);
    }

    /** Used after the sign-up is done: the cookie works once. */
    String clear() {
        return base("", Duration.ZERO);
    }

    private String base(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path(PATH)
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
