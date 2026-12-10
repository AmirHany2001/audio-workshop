package com.split.identity;

import com.split.config.AppProperties;
import java.time.Clock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes outbox rows. enqueue() joins the caller's transaction, so the row is saved together with the business
 * change (a new account). The MailQueued event is delivered only after that transaction commits.
 */
@Service
class AccountMailQueue {

    private final MailOutboxRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final int cooldownSeconds;

    AccountMailQueue(MailOutboxRepository repository, ApplicationEventPublisher events, Clock clock,
            AppProperties properties) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
        this.cooldownSeconds = properties.mail().cooldownSeconds();
    }

    @Transactional
    void enqueue(Long userId, MailOutboxType type) {
        repository.save(new MailOutbox(userId, type, clock.instant()));
        events.publishEvent(new MailQueued());
    }

    /**
     * Same, but skipped when the same type was queued for this account within the cooldown. This is what stops
     * someone from flooding a victim's inbox by repeating "register" or "resend" for the victim's address.
     * Two requests at the very same moment may both pass the check; one extra mail is accepted.
     *
     * @return true if a row was queued
     */
    @Transactional
    boolean enqueueUnlessRecent(Long userId, MailOutboxType type) {
        if (cooldownSeconds > 0
                && repository.existsByUserIdAndTypeAndCreatedAtAfter(userId, type,
                        clock.instant().minusSeconds(cooldownSeconds))) {
            return false;
        }
        enqueue(userId, type);
        return true;
    }
}
