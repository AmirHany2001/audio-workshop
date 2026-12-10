package com.split.identity;

import com.split.platform.TokenHasher;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Invite code storage. Only the SHA-256 of a code is stored, never the code. */
@Component
class InviteCodes {

    private final JdbcClient jdbc;

    InviteCodes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Uses one use of the code, in ONE atomic statement: the checks and the increment cannot be separated,
     * so two requests can never both take the last use (the database locks the row while it updates).
     * Runs inside the caller's transaction, so a later failure gives the use back.
     *
     * @return the invite id, or empty when the code is unknown, used up, expired or revoked
     */
    Optional<Long> consume(String code) {
        return jdbc.sql("""
                        UPDATE invite_codes
                           SET used_count = used_count + 1
                         WHERE code_hash = :hash
                           AND revoked_at IS NULL
                           AND (expires_at IS NULL OR expires_at > now())
                           AND used_count < max_uses
                        RETURNING id
                        """)
                .param("hash", TokenHasher.sha256Hex(normalize(code)))
                .query(Long.class)
                .optional();
    }

    /** Gives back one use taken by consume() in the same transaction (the registration turned out not to be new). */
    void giveBack(Long inviteId) {
        jdbc.sql("UPDATE invite_codes SET used_count = used_count - 1 WHERE id = :id AND used_count > 0")
                .param("id", inviteId)
                .update();
    }

    /**
     * The form that is hashed: no spaces or dashes, upper case. "k7qm 4xd9-tr2w" and "K7QM-4XD9-TR2W" are the same
     * code, so a hand-typed code does not fail on formatting.
     */
    static String normalize(String code) {
        return code.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
    }

    /** Stores a new code (hash only). Returns its id. */
    Long create(String code, int maxUses, java.time.Instant expiresAt) {
        return jdbc.sql("""
                        INSERT INTO invite_codes (code_hash, max_uses, expires_at)
                        VALUES (:hash, :maxUses, :expiresAt)
                        RETURNING id
                        """)
                .param("hash", TokenHasher.sha256Hex(normalize(code)))
                .param("maxUses", maxUses)
                .param("expiresAt", expiresAt == null ? null : java.sql.Timestamp.from(expiresAt))
                .query(Long.class)
                .single();
    }
}
