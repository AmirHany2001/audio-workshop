package com.split.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/**
 * For @WebMvcTest slices, which load only the web layer and so not our real SecurityConfig. It lets every
 * request through, so these tests check controllers and error shapes, not security rules.
 * The real rules are tested in the full-context tests.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PermitAllSecurityConfig {

    @Bean
    SecurityFilterChain permitAll(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable).authorizeHttpRequests(r -> r.anyRequest().permitAll());
        return http.build();
    }
}
