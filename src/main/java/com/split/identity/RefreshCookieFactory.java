package com.split.identity;

import com.split.config.AppProperties;
import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Builds the Set-Cookie value for the refresh token.
 * HttpOnly: JavaScript cannot read it (XSS cannot steal it). Secure: HTTPS only. SameSite=Lax: not sent on
 * cross-site POSTs. Path: the browser sends it only to the auth endpoints, not to every request.
 */
@Component
class RefreshCookieFactory {

    static final String NAME = "aw_refresh";
    private static final String PATH = "/api/v1/auth";

    private final boolean secure;

    RefreshCookieFactory(AppProperties properties) {
        this.secure = properties.refresh().cookieSecure();
    }

    String issue(IssuedRefresh refresh) {
        return base(refresh.value(), refresh.maxAge());
    }

    /** Same name and path with Max-Age=0: the browser deletes the cookie. */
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
