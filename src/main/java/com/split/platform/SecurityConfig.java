package com.split.platform;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * TEMPORARY, permissive (task S1-2). Adding Spring Security locks every endpoint by default; until the real
 * rules arrive in S1-3 this chain lets everything through. CSRF protection is off because the API is stateless
 * (no server session); the refresh cookie gets its own protection in S1-4 (SameSite, see ADR-003).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll());
        return http.build();
    }
}
