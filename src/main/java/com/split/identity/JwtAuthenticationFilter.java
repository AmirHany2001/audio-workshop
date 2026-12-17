package com.split.identity;

import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads "Authorization: Bearer ...", verifies the token, then loads the user row and requires status ACTIVE
 * (so suspending an account stops its tokens at once). On success it puts an AuthUser in the SecurityContext.
 * It never answers errors itself: a missing or bad token just leaves the request anonymous, and the authorization
 * rules then answer 401 on protected endpoints. This keeps public endpoints working even if a client sends a
 * stale token.
 *
 * It is created with "new" in SecurityConfig and is NOT a Spring bean: a Filter bean would also be registered
 * in the servlet container and run outside the security chain.
 */
class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    static final String USER_ID = "userId";
    /** The request attribute the access log filter reads; the same number as the MDC key. */
    public static final String USER_ID_ATTRIBUTE = "aw.userId";
    private static final String BEARER = "Bearer ";

    private final JwtDecoder decoder;
    private final UserRepository users;

    JwtAuthenticationFilter(JwtDecoder decoder, UserRepository users) {
        this.decoder = decoder;
        this.users = users;
    }

    /**
     * A streamed download (StreamingResponseBody) finishes in a second, "async" dispatch of the same request, and
     * Spring Security checks authorization again there. By default this filter skips that dispatch, so the check
     * would see an anonymous caller and fail after the file was already sent ("response is already committed").
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER)) {
            authenticate(header.substring(BEARER.length()).trim());
        }
        try {
            if (SecurityContextHolder.getContext().getAuthentication() != null
                    && SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof AuthUser user) {
                MDC.put(USER_ID, String.valueOf(user.id()));
                request.setAttribute(USER_ID_ATTRIBUTE, user.id());   // the access log reads it after this filter is done
            }
            chain.doFilter(request, response);
        } finally {
            MDC.remove(USER_ID);
        }
    }

    private void authenticate(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            Long userId = Long.valueOf(jwt.getSubject());
            users.findById(userId)
                    .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                    .ifPresent(this::signIn);
        } catch (JwtException | NumberFormatException e) {
            log.debug("Rejected a bearer token: {}", e.getClass().getSimpleName());   // never log the token itself
        }
    }

    private void signIn(User user) {
        AuthUser principal = new AuthUser(user.getId(), user.getRole());
        var authentication = new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
