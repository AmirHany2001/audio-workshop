package com.split.identity;

import com.split.platform.ApiException;
import com.split.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Confirms an e-mail address with the one-time token, and re-queues the verification mail on request. */
@Service
class EmailVerificationService {

    private final EmailTokens tokens;
    private final UserRepository users;
    private final AccountMailQueue queue;

    EmailVerificationService(EmailTokens tokens, UserRepository users, AccountMailQueue queue) {
        this.tokens = tokens;
        this.users = users;
        this.queue = queue;
    }

    /**
     * Token use and "verified" are ONE transaction: if the second step failed, the token would not be burned.
     * Using the same link twice gives the same error as a wrong link.
     */
    @Transactional
    void verify(String token) {
        Long userId = tokens.consume(token.trim(), EmailTokenPurpose.VERIFY_EMAIL)
                .orElseThrow(() -> new ApiException(AuthErrorCode.EMAIL_TOKEN_INVALID));
        users.markEmailVerified(userId);
    }

    /**
     * Always looks the same to the caller (202). Only an existing, unverified account gets a mail, and at most one
     * per cooldown, so this cannot be used to find accounts or to flood an inbox.
     */
    void resend(String email) {
        users.findByEmailIgnoreCase(email.trim())
                .filter(user -> user.getEmailVerifiedAt() == null)
                .ifPresent(user -> queue.enqueueUnlessRecent(user.getId(), MailOutboxType.VERIFY_EMAIL));
    }
}
