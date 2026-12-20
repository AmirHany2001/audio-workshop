package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.TooManyRequestsException;
import com.split.user.AccountDataEraser;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Deletes an account and everything it owns, in an order that a crash cannot break:
 * <ol>
 * <li>confirm and CLOSE the account (status DELETING, tokens revoked) in one short transaction;</li>
 * <li>remove the files from storage through every {@link AccountDataEraser} (no transaction open; the keys are
 * still in the database);</li>
 * <li>delete the user row: the database cascades to clips, jobs, tokens, consents and the rest.</li>
 * </ol>
 * If step 2 or 3 fails the account stays DELETING and {@link AccountDeletionRecovery} finishes it later. The
 * deletion log line carries the user id only: no e-mail, no confirmation text.
 */
@Service
class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    private final AccountDeletionSteps steps;
    private final List<AccountDataEraser> erasers;
    private final UserRepository users;
    private final Clock clock;
    private final LoginAttempts attempts;

    AccountDeletionService(AccountDeletionSteps steps, List<AccountDataEraser> erasers, UserRepository users,
            Clock clock, LoginAttempts attempts) {
        this.steps = steps;
        this.erasers = erasers;
        this.users = users;
        this.clock = clock;
        this.attempts = attempts;
    }

    /** The user asked for it. A failure after the account was closed still answers success: the recovery finishes it. */
    void delete(long userId, String confirmation) {
        confirmWithLock(userId, confirmation);
        log.info("account_deletion_started");
        try {
            finish(userId);
        } catch (RuntimeException e) {
            log.error("account_deletion_interrupted; the recovery job will finish it", e);
        }
    }

    /**
     * A wrong confirmation counts toward the same lock as wrong sign-in passwords, so a stolen access token cannot be
     * used to guess the password here. The count is written outside the transaction of {@code steps.begin}, which
     * rolls back when it throws.
     */
    private void confirmWithLock(long userId, String confirmation) {
        User user = users.findById(userId).orElse(null);
        if (user != null) {
            Duration locked = attempts.lockRemaining(user.getEmail(), user).orElse(null);
            if (locked != null) {
                throw new TooManyRequestsException(AuthErrorCode.TOO_MANY_ATTEMPTS, locked.toSeconds() + 1);
            }
        }
        try {
            steps.begin(userId, confirmation);
        } catch (ApiException e) {
            if (user != null && e.getErrorCode() == AuthErrorCode.DELETE_CONFIRMATION_INVALID) {
                attempts.recordFailure(user.getEmail(), user);
            }
            throw e;
        }
    }

    /** The administrator removed the account: no password to check, the same closing and erasing as for the owner. */
    void deleteByAdmin(long userId) {
        steps.beginByAdmin(userId);
        log.info("account_deletion_started_by_admin");
        try {
            finish(userId);
        } catch (RuntimeException e) {
            log.error("account_deletion_interrupted; the recovery job will finish it", e);
        }
    }

    /** Steps 2 and 3. Safe to repeat. */
    void finish(long userId) {
        for (AccountDataEraser eraser : erasers) {
            eraser.erase(userId);
        }
        steps.removeRow(userId);
        log.info("account_deletion_done");
    }

    /** @return how many interrupted deletions were finished */
    int resumeInterrupted(Duration olderThan) {
        int done = 0;
        for (Long id : users.deletionsStartedBefore(clock.instant().minus(olderThan))) {
            try {
                finish(id);
                done++;
            } catch (RuntimeException e) {
                log.error("account_deletion_retry_failed; will try again", e);
            }
        }
        return done;
    }
}
