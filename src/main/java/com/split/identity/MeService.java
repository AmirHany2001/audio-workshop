package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The signed-in user's own profile. The controller calls this; it does not touch the repository or the entity. */
@Service
class MeService {

    private final UserRepository users;

    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    MeService(UserRepository users, RefreshTokenRepository refreshTokens, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    /**
     * Revokes every refresh token of the account, so no device can renew its session. An access token that was already
     * issued still works until it expires (15 minutes): it is a signed token the server does not look up.
     */
    @Transactional
    void signOutEverywhere(long userId) {
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    MeResponse update(long userId, String preferredLanguage) {
        users.updatePreferredLanguage(userId, preferredLanguage);
        return get(userId);
    }

    MeResponse get(long userId) {
        User user = users.findById(userId).orElseThrow(() -> new ApiException(CommonErrorCode.UNAUTHENTICATED));
        return new MeResponse(user.getId(), user.getEmail(), user.getRole(), user.getPreferredLanguage(),
                user.getEmailVerifiedAt() != null, user.getPasswordHash() != null);
    }
}
