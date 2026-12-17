package com.split.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One refresh token. Only the SHA-256 hash of the token is stored, never the token itself, so a leaked
 * database cannot be used to sign in. All tokens issued from one login share a familyId.
 * Maps to "refresh_tokens" (V2__refresh_tokens.sql).
 */
@Entity
@Table(name = "refresh_tokens")
class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Filled by the database default (now()), so the entity never writes it. */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** True: "remember me" (14 days, survives closing the browser). False: a session login (shorter, cookie without Max-Age). */
    @Column(name = "persistent", nullable = false, updatable = false)
    private boolean persistent = true;

    protected RefreshToken() {
    }

    RefreshToken(Long userId, String tokenHash, UUID familyId, Instant expiresAt, boolean persistent) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
        this.persistent = persistent;
    }

    boolean isPersistent() {
        return persistent;
    }

    Long getId() {
        return id;
    }

    Long getUserId() {
        return userId;
    }

    UUID getFamilyId() {
        return familyId;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    Instant getRotatedAt() {
        return rotatedAt;
    }

    Instant getRevokedAt() {
        return revokedAt;
    }

    /** Marks the token as exchanged for a new one. Only the first exchange sets the time. */
    void markRotated(Instant now) {
        if (rotatedAt == null) {
            rotatedAt = now;
        }
    }
}
