package com.split.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Case-insensitive lookup that matches the unique index on lower(email). */
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(@Param("email") String email);

    /**
     * Loads the user and LOCKS the row until the surrounding transaction ends (SELECT ... FOR UPDATE). Another
     * transaction that asks for the same lock waits here. It only works inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockById(@Param("id") Long id);

    /** The stable Google user id (the OIDC "sub" claim). Never match a Google account by email alone. */
    Optional<User> findByGoogleSub(String googleSub);

    /**
     * Counts one failed login in ONE atomic statement (the database does the arithmetic under a row lock, so two
     * simultaneous failures are both counted) and sets locked_until when the count reaches maxFailures.
     * If an earlier lock has already expired, counting starts again from 1.
     * It has its own transaction on purpose: it must commit even though the login then answers 401.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET
              failed_login_count = CASE WHEN locked_until IS NOT NULL AND locked_until <= :now
                                        THEN 1 ELSE failed_login_count + 1 END,
              locked_until = CASE
                WHEN (CASE WHEN locked_until IS NOT NULL AND locked_until <= :now
                           THEN 1 ELSE failed_login_count + 1 END) >= :maxFailures THEN :lockUntil
                WHEN locked_until IS NOT NULL AND locked_until <= :now THEN NULL
                ELSE locked_until END
            WHERE id = :id
            """, nativeQuery = true)
    int recordLoginFailure(@Param("id") Long id, @Param("now") Instant now,
            @Param("maxFailures") int maxFailures, @Param("lockUntil") Instant lockUntil);

    /** After a correct password: forget earlier failures and any expired lock. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET failed_login_count = 0, locked_until = NULL WHERE id = :id", nativeQuery = true)
    int clearLoginFailures(@Param("id") Long id);

    /**
     * Sets a new password after a reset, in one statement: new hash, address counted as verified (the owner got the
     * mail), failed-login counter and lock cleared (the owner must be able to sign in right away).
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET password_hash = :hash,
                             email_verified_at = COALESCE(email_verified_at, now()),
                             failed_login_count = 0,
                             locked_until = NULL
             WHERE id = :id
            """, nativeQuery = true)
    int resetPassword(@Param("id") Long id, @Param("hash") String hash);

    /** The user's saved language: used for e-mails and as the starting language of a new device. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET preferred_language = :language, updated_at = now() WHERE id = :id",
            nativeQuery = true)
    int updatePreferredLanguage(@Param("id") Long id, @Param("language") String language);

    /**
     * Attaches a Google identity to an existing account, only if it has none yet (atomic: of two simultaneous links,
     * one wins). A unique index on google_sub stops the same Google account from being attached to two users.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET google_sub = :sub, updated_at = now() WHERE id = :id AND google_sub IS NULL",
            nativeQuery = true)
    int linkGoogle(@Param("id") Long id, @Param("sub") String googleSub);

    /** Marks the address as confirmed. Idempotent: an already verified account keeps its first timestamp. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET email_verified_at = now() WHERE id = :id AND email_verified_at IS NULL",
            nativeQuery = true)
    int markEmailVerified(@Param("id") Long id);

    /** How many accounts can still sign in as this role (the last administrator must not delete itself). */
    long countByRoleAndStatus(Role role, UserStatus status);

    /** Closes the account for the deletion, in one statement; the timestamp tells the recovery job how old it is. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET status = 'DELETING', updated_at = now() WHERE id = :id", nativeQuery = true)
    int markDeleting(@Param("id") Long id);

    /** Accounts whose deletion started before the cutoff and did not finish (the server stopped in the middle). */
    @Query(value = "SELECT id FROM users WHERE status = 'DELETING' AND updated_at < :cutoff", nativeQuery = true)
    List<Long> deletionsStartedBefore(@Param("cutoff") Instant cutoff);

    /** Admin: stops sign-in until the given moment (S1-30). Only an ACTIVE or already SUSPENDED account changes. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET status = 'SUSPENDED', suspended_until = :until, updated_at = now()
             WHERE id = :id AND status IN ('ACTIVE','SUSPENDED')
            """, nativeQuery = true)
    int suspend(@Param("id") Long id, @Param("until") Instant until);

    /** Admin ban: the account row stays closed (BANNED). Not for an account being deleted. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET status = 'BANNED', suspended_until = NULL, updated_at = now()
             WHERE id = :id AND status IN ('ACTIVE','SUSPENDED','BANNED')
            """, nativeQuery = true)
    int ban(@Param("id") Long id);

    /** Lifts a suspension (early, or because it ran out) or a ban. Never touches an account being deleted. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET status = 'ACTIVE', suspended_until = NULL, updated_at = now()
             WHERE id = :id AND status IN ('SUSPENDED','BANNED')
            """, nativeQuery = true)
    int restoreAccess(@Param("id") Long id);
}
