package com.split.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Used when app.mail.provider is "none" (the default when nothing is configured). It sends nothing and says so
 * once at startup. Mails are not lost: they stay PENDING in the outbox and go out after a provider is configured.
 */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "provider", havingValue = "none", matchIfMissing = true)
class NoMailSender implements MailSender {

    private static final Logger log = LoggerFactory.getLogger(NoMailSender.class);

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public void send(MailMessage message) {
        throw new IllegalStateException("No mail provider is configured");
    }

    @EventListener(ApplicationReadyEvent.class)
    void warnOnce() {
        log.warn("No mail provider is configured (app.mail.provider=none): e-mails wait in the outbox and are sent "
                + "after MAIL_PROVIDER, MAIL_FROM and the provider key are set");
    }
}
