package com.split.mail;

/**
 * A mail was not accepted by the provider. retryable=false means trying again cannot help (a rejected address or
 * a wrong API key), so the outbox row is closed as FAILED at once instead of being retried.
 * The message must never contain the mail text, the recipient or a key.
 */
public class MailSendException extends RuntimeException {

    private final boolean retryable;

    public MailSendException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
