package com.split.mail;

/**
 * The port: "send this e-mail". The rest of the application knows only this interface, never the provider behind it
 * (SMTP to Mailpit in development, Resend in production). Changing provider means writing one new adapter.
 */
public interface MailSender {

    /** False when no provider is configured. The dispatcher then leaves mails waiting in the outbox. */
    boolean available();

    /** @throws MailSendException if the mail was not accepted; its retryable flag says whether to try again */
    void send(MailMessage message);
}
