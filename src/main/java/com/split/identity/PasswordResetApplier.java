package com.split.identity;

import com.split.platform.ApiException;
import com.split.user.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database part of a reset, in ONE transaction: use the token, set the new password, sign the account out
 * everywhere. If any step fails, all roll back, so the token is not burned without the password changing.
 * A separate bean from PasswordResetService so the @Transactional proxy applies (see AccountCreator).
 */
@Service
class PasswordResetApplier {

    private final EmailTokens tokens;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    PasswordResetApplier(EmailTokens tokens, UserRepository users, RefreshTokenRepository refreshTokens,
            Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    @Transactional
    void apply(String token, String passwordHash) {
        Long userId = tokens.consume(token, EmailTokenPurpose.RESET_PASSWORD)
                .orElseThrow(() -> new ApiException(AuthErrorCode.RESET_TOKEN_INVALID));
        users.resetPassword(userId, passwordHash);
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    /** A signed-in change: set the new password and sign the account out everywhere, in one transaction. */
    @Transactional
    void replacePassword(long userId, String passwordHash) {
        users.resetPassword(userId, passwordHash);
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }
}
