package com.split.identity;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.split.config.AppProperties;
import com.split.platform.TokenHasher;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Counts wrong passwords and locks an email after too many in a row.
 *
 * For an existing account the counter lives in the users table (failed_login_count, locked_until), so it survives
 * a restart. For an email that does NOT exist there is no row, so the same counting is done in a bounded in-memory
 * cache keyed by the hash of the email. Both kinds of email therefore behave the same: after maxFailures wrong
 * attempts both get the same 429 with the same Retry-After. If only real accounts could be locked, the 429 would
 * tell an attacker which emails are registered.
 *
 * Known limits (accepted): the in-memory part is lost on restart and is not shared between instances; failures on
 * unknown emails are forgotten after a day, while real accounts keep theirs until a correct login.
 */
@Component
class LoginAttempts {

    private record Attempt(int count, Instant lockedUntil) {
    }

    private static final int MAX_TRACKED_EMAILS = 10_000;   // bounded: random emails cannot fill the memory

    private final UserRepository users;
    private final Clock clock;
    private final int maxFailures;
    private final Duration lockDuration;
    private final Cache<String, Attempt> unknownEmails = Caffeine.newBuilder()
            .maximumSize(MAX_TRACKED_EMAILS)
            .expireAfterWrite(Duration.ofDays(1))
            .build();

    LoginAttempts(UserRepository users, Clock clock, AppProperties properties) {
        this.users = users;
        this.clock = clock;
        this.maxFailures = properties.lockout().maxFailures();
        this.lockDuration = Duration.ofMinutes(properties.lockout().lockMinutes());
    }

    /** Time left on the lock, or empty if the email may try. user is null when the email is not registered. */
    Optional<Duration> lockRemaining(String email, User user) {
        Instant now = clock.instant();
        Instant until = user != null ? user.getLockedUntil() : currentUnknown(email);
        return until != null && until.isAfter(now) ? Optional.of(Duration.between(now, until)) : Optional.empty();
    }

    void recordFailure(String email, User user) {
        Instant now = clock.instant();
        if (user != null) {
            users.recordLoginFailure(user.getId(), now, maxFailures, now.plus(lockDuration));
        } else {
            unknownEmails.asMap().compute(key(email), (k, old) -> next(old, now));   // atomic per key
        }
    }

    void recordSuccess(User user) {
        if (user.getFailedLoginCount() > 0 || user.getLockedUntil() != null) {
            users.clearLoginFailures(user.getId());
        }
    }

    private Attempt next(Attempt old, Instant now) {
        boolean startOver = old == null || (old.lockedUntil() != null && !old.lockedUntil().isAfter(now));
        int count = startOver ? 1 : old.count() + 1;   // an expired lock means: count from the start
        return new Attempt(count, count >= maxFailures ? now.plus(lockDuration) : null);
    }

    private Instant currentUnknown(String email) {
        Attempt attempt = unknownEmails.getIfPresent(key(email));
        return attempt == null ? null : attempt.lockedUntil();
    }

    private static String key(String email) {
        return TokenHasher.sha256Hex(email.trim().toLowerCase(Locale.ROOT));   // no plain email kept in memory
    }
}
