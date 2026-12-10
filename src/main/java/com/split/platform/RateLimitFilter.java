package com.split.platform;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits how often login and register can be called. Over a limit: 429 with Retry-After, before the controller
 * (and BCrypt) runs. Two checks, both must pass:
 * 1. Per client address, from request.getRemoteAddr() (never from a raw header we read ourselves).
 * 2. A global bucket for all addresses together.
 *
 * Why two: with server.forward-headers-strategy=framework, Spring puts the LEFTMOST X-Forwarded-For entry into
 * remoteAddr. Through the Vercel rewrite that is the real client, but a client that calls the API host directly can
 * send any value there and get a fresh per-address bucket each time (measured in RateLimitBackstopIntegrationTest).
 * The global bucket does not depend on any header, so it still bounds the total number of password checks (BCrypt
 * is the expensive part on a 0.1 CPU host). Per-account lockout (LoginAttempts) is not affected by this either.
 *
 * Created with "new" in SecurityConfig and NOT a Spring bean, like JwtAuthenticationFilter (a Filter bean would also
 * be registered in the servlet container, outside the security chain).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /** path -> name of the limit group, so login and register have separate buckets. */
    private static final Map<String, String> LIMITED = Map.of(
            "/api/v1/auth/login", "login",
            "/api/v1/auth/register", "register",
            "/api/v1/auth/verify-email", "verify",
            "/api/v1/auth/verify-email/resend", "resend",
            "/api/v1/auth/password-reset/request", "reset-request",
            "/api/v1/auth/password-reset/confirm", "reset-confirm",
            // A second place where an invite code can be tried, so it is limited like register.
            "/api/v1/auth/google/invite", "google-invite");

    private final RateLimiter limiter;
    private final ApiErrorWriter writer;

    public RateLimitFilter(RateLimiter limiter, ApiErrorWriter writer) {
        this.limiter = limiter;
        this.writer = writer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !LIMITED.containsKey(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String group = LIMITED.get(request.getRequestURI());
        long waitSeconds = limiter.tryAcquireForClient(group, request.getRemoteAddr());
        if (waitSeconds == 0) {
            waitSeconds = limiter.tryAcquireGlobal(group);
        }
        if (waitSeconds > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(waitSeconds));
            writer.write(request, response, CommonErrorCode.TOO_MANY_REQUESTS);
            return;
        }
        chain.doFilter(request, response);
    }
}
