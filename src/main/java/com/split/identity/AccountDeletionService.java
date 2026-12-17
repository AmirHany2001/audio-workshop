package com.split.identity;

import com.split.user.AccountDataEraser;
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

    AccountDeletionService(AccountDeletionSteps steps, List<AccountDataEraser> erasers, UserRepository users,
            Clock clock) {
        this.steps = steps;
        this.erasers = erasers;
        this.users = users;
        this.clock = clock;
    }

    /** The user asked for it. A failure after the account was closed still answers success: the recovery finishes it. */
    void delete(long userId, String confirmation) {
        steps.begin(userId, confirmation);
        log.info("account_deletion_started");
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
