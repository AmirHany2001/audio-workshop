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
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "error.accountSuspended"),

    /** The administrator closed this account or e-mail address. Said after the password is right; also at sign-up. */
    ACCOUNT_BANNED(HttpStatus.FORBIDDEN, "error.accountBanned"),

    /** Admin: no account with this id (or it is already being deleted). */
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "error.userNotFound"),

    /** Admin: an administrator cannot be suspended, banned, deleted or reset by the admin tools (nor can oneself). */
    ADMIN_TARGET_FORBIDDEN(HttpStatus.FORBIDDEN, "error.adminTargetForbidden"),

    /** Admin: that mail was already queued a moment ago for this account; wait before sending it again. */
    MAIL_RECENTLY_SENT(HttpStatus.TOO_MANY_REQUESTS, "error.mailRecentlySent"),

    /** Admin: the address is already confirmed, so there is nothing to resend. */
    ALREADY_VERIFIED(HttpStatus.CONFLICT, "error.alreadyVerified"),

    /** Admin: no such ban or invite code. */
    ADMIN_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "error.adminItemNotFound"),

    /**
     * Too many wrong passwords for this email. Said the same way for emails that exist and emails that do not,
     * so it cannot be used to discover accounts. The answer carries a Retry-After header.
     */
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "error.tooManyAttempts"),

    /** Missing, unknown, expired, revoked or logged-out refresh token: one answer, the client must sign in again. */
    REFRESH_INVALID(HttpStatus.UNAUTHORIZED, "error.refreshInvalid"),

    /** An old token was used again after the grace window: possible theft, the whole login family is revoked. */
    REFRESH_REUSED(HttpStatus.UNAUTHORIZED, "error.refreshReused"),

    /** Said only after the password was correct. The client offers "send the mail again". */
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "error.emailNotVerified"),

    /** Unknown, already used, expired or replaced e-mail link: one answer for all of them. */
    EMAIL_TOKEN_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "error.emailTokenInvalid"),

    /** Unknown, already used, expired or replaced password-reset link: one answer for all of them. */
    RESET_TOKEN_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "error.resetTokenInvalid"),

    /** The Google sign-up step has no valid, unexpired pending cookie (or it was already used). Start again with Google. */
    GOOGLE_SIGNUP_INVALID(HttpStatus.UNAUTHORIZED, "error.googleSignupInvalid"),

    /** Account deletion: the password (or, for a Google-only account, the e-mail address) typed to confirm is wrong. */
    DELETE_CONFIRMATION_INVALID(HttpStatus.FORBIDDEN, "error.deleteConfirmationInvalid"),

    /** The only administrator cannot delete itself: nobody would be left to run the service. */
    LAST_ADMIN(HttpStatus.CONFLICT, "error.lastAdmin"),

    /** Change password: the account has no password (Google only). It can create one through "forgot password". */
    NO_PASSWORD(HttpStatus.CONFLICT, "error.noPassword"),

    /** Change password: the current password typed is wrong. Counts toward the same lock as wrong sign-in passwords. */
    CURRENT_PASSWORD_INVALID(HttpStatus.FORBIDDEN, "error.currentPasswordInvalid"),

    /** Change password: the new password is the same as the current one. */
    PASSWORD_UNCHANGED(HttpStatus.UNPROCESSABLE_CONTENT, "error.passwordUnchanged");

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
