package com.split.identity;

import com.split.platform.SecureTokenGenerator;
import com.split.platform.TokenHasher;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-time e-mail tokens. Only the SHA-256 of a token is stored (like refresh tokens and invite codes).
 * Using a token is ONE atomic UPDATE, so two requests with the same link cannot both succeed.
 */
@Component
class EmailTokens {

    private final JdbcClient jdbc;
    private final SecureTokenGenerator generator;
    private final Clock clock;

    EmailTokens(JdbcClient jdbc, SecureTokenGenerator generator, Clock clock) {
        this.jdbc = jdbc;
        this.generator = generator;
        this.clock = clock;
    }

    /** Creates a token and cancels the older unused ones of the same purpose (a new link replaces the old). */
    @Transactional
    String issue(Long userId, EmailTokenPurpose purpose) {
        jdbc.sql("UPDATE email_tokens SET used_at = now() WHERE user_id = :u AND purpose = :p AND used_at IS NULL")
                .param("u", userId).param("p", purpose.name()).update();

        String raw = generator.next();
        Instant expiresAt = clock.instant().plus(purpose.lifetime());
        jdbc.sql("INSERT INTO email_tokens (user_id, purpose, token_hash, expires_at) VALUES (:u, :p, :h, :e)")
                .param("u", userId).param("p", purpose.name()).param("h", TokenHasher.sha256Hex(raw))
                .param("e", java.sql.Timestamp.from(expiresAt)).update();
        return raw;
    }

    /**
     * Uses the token. The checks and the "mark as used" are one statement: the database locks the row, so of
     * two simultaneous requests only one matches.
     *
     * @return the user id, or empty if the token is unknown, already used, expired or has another purpose
     */
    @Transactional
    Optional<Long> consume(String raw, EmailTokenPurpose purpose) {
        return jdbc.sql("""
                        UPDATE email_tokens
                           SET used_at = now()
                         WHERE token_hash = :h
                           AND purpose = :p
                           AND used_at IS NULL
                           AND expires_at > now()
                        RETURNING user_id
                        """)
                .param("h", TokenHasher.sha256Hex(raw)).param("p", purpose.name())
                .query(Long.class).optional();
    }
}
