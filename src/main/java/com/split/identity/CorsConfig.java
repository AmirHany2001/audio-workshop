package com.split.identity;

import com.split.config.AppProperties;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * CORS: which other websites may call the API from a browser. Only the origins in app.cors.allowed-origins
 * (never "*"). Spring Security runs this before authentication, so preflight (OPTIONS) requests are answered
 * without a token.
 */
@Configuration
class CorsConfig {

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(properties.cors().allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept-Language", "X-Request-Id",
                RefreshController.CSRF_HEADER));
        config.setExposedHeaders(List.of("Content-Range", "Accept-Ranges", "Content-Disposition", "Retry-After",
                "X-Request-Id"));
        // The access token travels in the Authorization header. The refresh cookie is sent same-site through the
        // frontend's /api rewrite, so cross-origin requests do not need credentials.
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
