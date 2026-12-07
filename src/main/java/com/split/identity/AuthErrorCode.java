package com.split.identity;

import com.split.platform.ErrorCode;
import org.springframework.http.HttpStatus;

/** Errors of the sign-up and sign-in flows. The codes are part of the API contract: never reword them. */
public enum AuthErrorCode implements ErrorCode {

    /** One answer for every invite problem (unknown, used up, expired, revoked), so nobody can guess codes. */
    INVITE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "error.inviteInvalid"),

    /**
     * The email cannot be used. The message is deliberately vague: it must not reveal that the email is
     * already registered (account enumeration).
     */
    REGISTRATION_REJECTED(HttpStatus.UNPROCESSABLE_CONTENT, "error.registrationRejected"),

    REGISTRATION_CLOSED(HttpStatus.FORBIDDEN, "error.registrationClosed"),

    /** Wrong password, unknown email, or an account with no password: one answer for all three. */
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "error.invalidCredentials"),

    /** Shown only after the password was correct, so it does not help someone guess emails. */
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "error.accountSuspended");

    private final HttpStatus status;
    private final String messageKey;

    AuthErrorCode(HttpStatus status, String messageKey) {
        this.status = status;
        this.messageKey = messageKey;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String messageKey() {
        return messageKey;
    }
}
