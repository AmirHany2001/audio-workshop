package com.split.identity;

import com.split.config.AppProperties;
import com.split.mail.MailMessage;
import com.split.mail.MailSendException;
import com.split.mail.MailSender;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends the mails waiting in the outbox. Safe to run from several threads (right after a commit and from the
 * poller): rows are claimed with SKIP LOCKED and a lease, so each row is sent by one worker at a time.
 * It is deliberately NOT transactional: the network call must not run inside a database transaction.
 * The link and the token are created here, at send time, so the outbox never holds a usable secret.
 */
@Component
public class AccountMailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AccountMailDispatcher.class);
    private static final int BATCH_SIZE = 10;
    private static final int MAX_BATCHES_PER_RUN = 20;
    /** Longer than a normal send (the HTTP timeouts are 5 s and 10 s), shorter than a user would wait. */
    static final Duration LEASE = Duration.ofMinutes(2);

    private final OutboxStore store;
    private final UserRepository users;
    private final EmailTokens emailTokens;
    private final AccountMailTemplates templates;
    private final MailSender mailSender;
    private final String frontendBaseUrl;

    AccountMailDispatcher(OutboxStore store, UserRepository users, EmailTokens emailTokens,
            AccountMailTemplates templates, MailSender mailSender, AppProperties properties) {
        this.store = store;
        this.users = users;
        this.emailTokens = emailTokens;
        this.templates = templates;
        this.mailSender = mailSender;
        String base = properties.mail().frontendBaseUrl().trim();
        this.frontendBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** @return how many mails were handed to the provider in this run */
    public int dispatchDue() {
        if (!mailSender.available()) {
            return 0;   // no provider configured: the rows stay PENDING and nothing is lost
        }
        int sent = 0;
        for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
            List<ClaimedMail> claimed = store.claim(BATCH_SIZE, LEASE);
            if (claimed.isEmpty()) {
                break;
            }
            for (ClaimedMail mail : claimed) {
                if (process(mail)) {
                    sent++;
                }
            }
        }
        return sent;
    }

    private boolean process(ClaimedMail mail) {
        MailMessage message;
        try {
            User user = users.findById(mail.userId()).orElse(null);
            if (user == null) {
                store.recordFailure(mail.id(), false, "user no longer exists");
                return false;
            }
            message = build(mail, user);
            if (message == null) {
                store.markSent(mail.id());   // nothing to send any more (for example the address is verified)
                return false;
            }
            mailSender.send(message);
        } catch (MailSendException e) {
            log.warn("Mail {} ({}) was not sent: {} retryable={}", mail.id(), mail.type(), e.getMessage(),
                    e.isRetryable());
            store.recordFailure(mail.id(), e.isRetryable(), e.getMessage());
            return false;
        } catch (RuntimeException e) {
            log.warn("Mail {} ({}) failed: {}", mail.id(), mail.type(), e.getClass().getSimpleName());
            store.recordFailure(mail.id(), true, e.getClass().getSimpleName());
            return false;
        }
        try {
            store.markSent(mail.id());
        } catch (RuntimeException e) {
            // Sent but not recorded: the lease will run out and the mail will go out again (at-least-once).
            log.error("Mail {} was sent but could not be marked as sent; a duplicate may follow", mail.id(), e);
        }
        return true;
    }

    private MailMessage build(ClaimedMail mail, User user) {
        return switch (mail.type()) {
            case VERIFY_EMAIL -> {
                if (user.getEmailVerifiedAt() != null) {
                    yield null;
                }
                // The token goes in the URL fragment (#): browsers never send it to a server, so it stays out of
                // access logs and Referer headers. The frontend page reads it and sends it in a POST body.
                String token = emailTokens.issue(user.getId(), EmailTokenPurpose.VERIFY_EMAIL);
                yield templates.verify(user, frontendBaseUrl + "/verify-email#token=" + token);
            }
            case RESET_PASSWORD -> {
                String token = emailTokens.issue(user.getId(), EmailTokenPurpose.RESET_PASSWORD);
                yield templates.reset(user, frontendBaseUrl + "/reset-password#token=" + token);
            }
            case ACCOUNT_EXISTS_NOTICE -> templates.accountExists(user, frontendBaseUrl + "/login");
        };
    }
}
