package com.split.identity;

import com.split.config.AppProperties;
import com.split.platform.SecureTokenGenerator;
import com.split.platform.TokenHasher;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts, rotates and ends refresh-token families.
 * Rotation: every refresh exchanges the presented token for a new one. A token used again after the grace
 * window means it was copied, so the whole family is revoked (the thief and the owner both lose the session).
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository repository;
    private final UserRepository users;
    private final AccessTokenService accessTokens;
    private final SecureTokenGenerator generator;
    private final AppProperties.Refresh settings;
    private final Clock clock;

    RefreshTokenService(RefreshTokenRepository repository, UserRepository users, AccessTokenService accessTokens,
            SecureTokenGenerator generator, AppProperties properties, Clock clock) {
        this.repository = repository;
        this.users = users;
        this.accessTokens = accessTokens;
        this.generator = generator;
        this.settings = properties.refresh();
        this.clock = clock;
    }

    /** First token of a new login: starts a new family. */
    @Transactional
    public IssuedRefresh start(User user) {
        return issue(user.getId(), UUID.randomUUID());
    }

    /** Exchanges a refresh token for a new access token and a new refresh token. */
    @Transactional
    public RefreshResult rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return reject(RefreshResult.Reason.INVALID);
        }
        RefreshToken token = repository.findByTokenHash(TokenHasher.sha256Hex(rawToken)).orElse(null);
        if (token == null) {
            return reject(RefreshResult.Reason.INVALID);
        }
        Instant now = clock.instant();
        if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
            return reject(RefreshResult.Reason.INVALID);
        }
        User user = users.findById(token.getUserId()).orElse(null);
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            repository.revokeFamily(token.getFamilyId(), now);   // a suspended user keeps no live session
            return reject(RefreshResult.Reason.INVALID);
        }
        Instant rotatedAt = token.getRotatedAt();
        if (rotatedAt != null) {
            if (rotatedAt.plusSeconds(settings.graceSeconds()).isBefore(now)) {
                // Used again after the grace window: treat as theft. The commit of this revoke is the reason
                // the method returns a result instead of throwing.
                repository.revokeFamily(token.getFamilyId(), now);
                log.warn("Refresh token reuse detected: userId={} familyId={}", token.getUserId(), token.getFamilyId());
                return reject(RefreshResult.Reason.REUSED);
            }
            // Inside the grace window (two tabs at once): hand out a new child, revoke nothing.
        } else {
            token.markRotated(now);
        }
        IssuedRefresh next = issue(user.getId(), token.getFamilyId());
        return new RefreshResult.Rotated(accessTokens.issue(user), next);
    }

    /** Ends the login the token belongs to. Idempotent: unknown or already ended tokens are ignored. */
    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        repository.findByTokenHash(TokenHasher.sha256Hex(rawToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    private IssuedRefresh issue(Long userId, UUID familyId) {
        String raw = generator.next();
        Duration ttl = Duration.ofDays(settings.ttlDays());
        repository.save(new RefreshToken(userId, TokenHasher.sha256Hex(raw), familyId, clock.instant().plus(ttl)));
        return new IssuedRefresh(raw, ttl);
    }

    private static RefreshResult reject(RefreshResult.Reason reason) {
        return new RefreshResult.Rejected(reason);
    }
}
