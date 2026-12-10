package com.split.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Starts the dispatcher in the background. Two triggers, same effect:
 * - right after the transaction that queued a mail commits (the fast path: the mail leaves within seconds);
 * - every 30 seconds (the safety net: retries, mails queued before a restart, mails queued while the host slept).
 * The outbox row is the source of truth; these triggers only make it faster. Both are switched off by
 * app.mail.auto-dispatch=false, which tests use to run the dispatcher by hand.
 */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "auto-dispatch", havingValue = "true", matchIfMissing = true)
class AccountMailTrigger {

    private static final Logger log = LoggerFactory.getLogger(AccountMailTrigger.class);

    private final AccountMailDispatcher dispatcher;

    AccountMailTrigger(AccountMailDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Async("mailExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onMailQueued(MailQueued event) {
        run();
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT30S")
    void poll() {
        run();
    }

    private void run() {
        try {
            dispatcher.dispatchDue();
        } catch (RuntimeException e) {
            log.warn("Mail dispatch run failed: {}", e.getClass().getSimpleName());   // the next run retries
        }
    }
}
