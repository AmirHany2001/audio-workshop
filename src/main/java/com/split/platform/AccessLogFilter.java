package com.split.platform;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * One line per request, written when it ends: method, path TEMPLATE (/clips/{id}, never the real id, so lines group),
 * status, duration and the user id when there was one. The query string is never logged (it can hold tokens). The
 * health check goes to DEBUG so the keep-alive pings do not fill the log. Runs right after RequestIdFilter, so the
 * line carries the requestId.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class AccessLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("access");
    /** The attribute JwtAuthenticationFilter sets; copied here so platform does not depend on identity. */
    private static final String USER_ID_ATTRIBUTE = "aw.userId";

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String path = pattern != null ? pattern.toString() : (request.getRequestURI().startsWith("/actuator/health")
                    ? "/actuator/health" : "UNMATCHED");
            Object user = request.getAttribute(USER_ID_ATTRIBUTE);
            String line = "request method={} path={} status={} durationMs={} userId={}";
            if (path.startsWith("/actuator/health")) {
                log.debug(line, request.getMethod(), path, response.getStatus(), ms, user);
            } else {
                log.info(line, request.getMethod(), path, response.getStatus(), ms, user);
            }
        }
    }
}
