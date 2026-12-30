package com.split.identity;

import com.split.platform.ApiAccessDeniedHandler;
import com.split.platform.ApiAuthenticationEntryPoint;
import com.split.platform.ApiErrorWriter;
import com.split.platform.RateLimitFilter;
import com.split.platform.RateLimiter;
import com.split.user.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * The rules for every API request. Anything not listed is denied (default deny). The Google login has its own chain
 * (GoogleOAuthConfig, order 1) because it needs a short session; this one stays stateless.
 */
@Configuration
class SecurityConfig {

    @Bean
    @Order(2)
    SecurityFilterChain apiChain(HttpSecurity http, JwtDecoder jwtDecoder, UserRepository users,
            ApiAuthenticationEntryPoint entryPoint, ApiAccessDeniedHandler accessDeniedHandler,
            RateLimiter rateLimiter, ApiErrorWriter errorWriter) throws Exception {
        http
                // Stateless: no session. Each request proves itself with its token.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protects cookie-based sessions. The access token is sent in a header by our own code,
                // so the browser never attaches it by itself. The refresh cookie is protected by SameSite plus a required
                // header (see RefreshController).
                .csrf(AbstractHttpConfigurer::disable)
                // Uses the corsConfigurationSource bean (CorsConfig).
                .cors(Customizer.withDefaults())
                // Turn off the defaults we do not use (HTML login page, Basic auth popup).
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // These two write the standard JSON error (the filters run before Spring MVC).
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/api/v1/ping",
                                "/api/v1/auth/register",
                                "/api/v1/auth/registration-mode",
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout",
                                "/api/v1/auth/verify-email",
                                "/api/v1/auth/verify-email/resend",
                                "/api/v1/auth/password-reset/request",
                                "/api/v1/auth/password-reset/confirm",
                                "/api/v1/auth/google/invite",
                                "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/v1/me", "/api/v1/me/**", "/api/v1/clips", "/api/v1/clips/**",
                                "/api/v1/separations/**",
                                "/api/v1/voiceovers/**",
                                "/api/v1/melodies/**",
                                "/api/v1/sounds", "/api/v1/sounds/**").authenticated()
                        // ROLE_ADMIN comes from the database row on every request (JwtAuthenticationFilter).
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                // First of ours: a flood is refused before any token check or database lookup.
                .addFilterBefore(new RateLimitFilter(rateLimiter, errorWriter), AuthorizationFilter.class)
                .addFilterBefore(new JwtAuthenticationFilter(jwtDecoder, users), AuthorizationFilter.class);
        return http.build();
    }
}
