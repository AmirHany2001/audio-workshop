package com.split.identity;

import com.split.config.AppProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * The "pending sign-up" cookie value: a short-lived signed token that says "Google confirmed this sub and e-mail, the
 * person still has to give an invite code and accept the terms". Signed, so the browser cannot change the sub or the
 * e-mail. It uses the same key as access tokens but a DIFFERENT audience and a "purpose" claim, so one kind of token
 * is never accepted as the other: the access-token decoder rejects its audience, and this decoder rejects the access
 * token's audience.
 */
@Component
class GoogleSignupTokens {

    static final Duration LIFETIME = Duration.ofMinutes(10);
    private static final String PURPOSE = "google-signup";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final String issuer;
    private final String audience;
    private final Clock clock;

    GoogleSignupTokens(JwtEncoder encoder, AppProperties properties, Clock clock) {
        this.encoder = encoder;
        this.clock = clock;
        this.issuer = properties.jwt().issuer();
        this.audience = properties.jwt().audience() + ":" + PURPOSE;

        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withSecretKey(JwtConfig.signingKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        JwtTimestampValidator notExpired = new JwtTimestampValidator(Duration.ZERO);
        notExpired.setClock(clock);
        OAuth2TokenValidator<Jwt> rightAudience = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "wrong audience", null));
        OAuth2TokenValidator<Jwt> rightPurpose = jwt -> PURPOSE.equals(jwt.getClaimAsString("purpose"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "wrong purpose", null));
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                notExpired, new JwtIssuerValidator(issuer), rightAudience, rightPurpose));
        this.decoder = nimbus;
    }

    String issue(String googleSub, String email) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .claim("purpose", PURPOSE)
                .claim("google_sub", googleSub)
                .claim("email", email)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    /** Empty for a missing, malformed, expired, altered or wrong-kind token. */
    Optional<GoogleSignup> parse(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Jwt jwt = decoder.decode(token);
            String sub = jwt.getClaimAsString("google_sub");
            String email = jwt.getClaimAsString("email");
            if (sub == null || sub.isBlank() || email == null || email.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new GoogleSignup(sub, email));
        } catch (JwtException e) {
            return Optional.empty();
        }
    }
}
