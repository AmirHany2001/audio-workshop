package com.split.identity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database steps of sending a mail. Each method is its own small transaction, and none of them is held
 * open while the mail is sent over the network (a slow provider must not hold a pooled connection; the pool has 5).
 *   claim: take rows and lease them   ->   (send, outside any transaction)   ->   markSent or recordFailure
 * If the process dies during the send, the lease runs out and the row is taken again (at-least-once delivery).
 */
@Service
class OutboxStore {

    static final int MAX_ATTEMPTS = 5;
    /** Wait before attempt 2, 3, 4, 5 (minutes). */
    private static final long[] BACKOFF_MINUTES = {1, 5, 30, 120};

    private final MailOutboxRepository repository;
    private final Clock clock;

    OutboxStore(MailOutboxRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    List<ClaimedMail> claim(int limit, Duration lease) {
        Instant now = clock.instant();
        List<ClaimedMail> claimed = new ArrayList<>();
        for (MailOutbox row : repository.lockDue(now, limit)) {
            row.claim(now.plus(lease));
            claimed.add(new ClaimedMail(row.getId(), row.getUserId(), row.getType()));
        }
        return claimed;
    }

    @Transactional
    void markSent(Long id) {
        repository.findById(id).ifPresent(row -> row.markSent(clock.instant()));
    }

    /** A non-retryable error, or the last allowed attempt, closes the row as FAILED. Otherwise try again later. */
    @Transactional
    void recordFailure(Long id, boolean retryable, String reason) {
        repository.findById(id).ifPresent(row -> {
            if (!retryable || row.getAttempts() >= MAX_ATTEMPTS) {
                row.fail(reason);
            } else {
                int index = Math.min(row.getAttempts(), BACKOFF_MINUTES.length) - 1;
                row.retryAt(clock.instant().plus(Duration.ofMinutes(BACKOFF_MINUTES[Math.max(index, 0)])), reason);
            }
        });
    }
}
