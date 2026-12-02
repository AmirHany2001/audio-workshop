package com.split.spike;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * THROWAWAY (task S0-4). Answers the six cookie and rewrite questions in ADR-003.
 * Delete this package when the spike is finished. It has no security on purpose and stores nothing.
 */
@RestController
class CookieSpikeController {

    private static final String COOKIE = "aw_refresh_spike";

    /** Check 1: does Set-Cookie pass through the rewrite? */
    @PostMapping("/api/v1/spike/cookie")
    ResponseEntity<Map<String, String>> setCookie() {
        ResponseCookie cookie = ResponseCookie.from(COOKIE, "hello-" + System.currentTimeMillis())
                .httpOnly(true)
                .secure(true)
                .sameSite("Lax")
                .path("/api/v1/spike")
                .maxAge(Duration.ofMinutes(10))
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(Map.of("result", "cookie set"));
    }

    /** Checks 2, 3 and 6: is the cookie sent back, and what do we see about the caller? */
    @GetMapping("/api/v1/spike/cookie")
    Map<String, String> readCookie(
            @CookieValue(name = COOKIE, required = false) String cookie, HttpServletRequest request) {
        return Map.of(
                "cookieReceived", cookie == null ? "NO" : "YES (" + cookie + ")",
                "scheme", request.getScheme(),
                "remoteAddr", String.valueOf(request.getRemoteAddr()),
                "xForwardedFor", String.valueOf(request.getHeader("X-Forwarded-For")),
                "xForwardedProto", String.valueOf(request.getHeader("X-Forwarded-Proto")),
                "host", String.valueOf(request.getHeader("Host")));
    }
}
