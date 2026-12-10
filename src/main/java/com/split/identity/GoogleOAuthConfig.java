package com.split.identity;

import com.split.config.AppProperties;
import com.split.platform.ApiAuthenticationEntryPoint;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Sign in with Google (OpenID Connect, Authorization Code flow with PKCE). Only exists when GOOGLE_CLIENT_ID is set.
 *
 * Both URLs live under /api/ so the Vercel rewrite (/api/:path* to the API host) carries them with no extra rule:
 *   start:    GET /api/v1/auth/oauth2/authorization/google   (the frontend's "Sign in with Google" button links here)
 *   callback: GET /api/v1/auth/oauth2/callback               (the redirect URI registered at Google, on the frontend host)
 */
@Configuration
@ConditionalOnExpression("!'${app.google.client-id:}'.isBlank()")
class GoogleOAuthConfig {

    static final String START = "/api/v1/auth/oauth2/authorization";
    static final String CALLBACK = "/api/v1/auth/oauth2/callback";
    static final String REGISTRATION_ID = "google";

    /**
     * Built by hand from CommonOAuth2Provider.GOOGLE (Google's fixed endpoints), not from "issuer discovery": discovery
     * calls Google at startup, and the app (and every test) must start without network access to Google.
     * The redirect URI comes from configuration, never from the Host header of the request.
     */
    @Bean
    ClientRegistrationRepository googleClientRegistrations(AppProperties properties) {
        AppProperties.Google google = properties.google();
        ClientRegistration registration = CommonOAuth2Provider.GOOGLE.getBuilder(REGISTRATION_ID)
                .clientId(google.clientId())
                .clientSecret(google.clientSecret())
                .scope("openid", "profile", "email")
                .redirectUri(trimSlash(google.frontendBaseUrl()) + CALLBACK)
                .build();
        return new InMemoryClientRegistrationRepository(registration);
    }

    @Bean
    @Order(1)
    SecurityFilterChain googleChain(HttpSecurity http, ClientRegistrationRepository registrations,
            GoogleLoginSuccessHandler success, GoogleLoginFailureHandler failure,
            ApiAuthenticationEntryPoint entryPoint) throws Exception {
        // PKCE is on by default only for public clients; we send it as well, as defence in depth for the code.
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(registrations, START);
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());

        http
                .securityMatcher("/api/v1/auth/oauth2/**")
                // A short session holds state, nonce and the PKCE verifier between the two redirects.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // Both requests are GET navigations; "state" is the protection against a forged callback.
                .csrf(AbstractHttpConfigurer::disable)
                // Any other path here is refused with our JSON 401, not Spring's redirect to a login page.
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(START + "/**", CALLBACK).permitAll()
                        .anyRequest().denyAll())
                .oauth2Login(login -> login
                        .clientRegistrationRepository(registrations)
                        .authorizationEndpoint(endpoint -> endpoint
                                .baseUri(START)
                                .authorizationRequestResolver(resolver))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri(CALLBACK))
                        .successHandler(success)
                        .failureHandler(failure));
        return http.build();
    }

    static String trimSlash(String url) {
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
