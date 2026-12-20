package com.split.identity;

import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * Decides, at a sign-in, whether an account may come in. A suspension that has run out is lifted here, at the moment
 * somebody signs in, so it ends exactly on time without a background job (the hourly housekeeping only tidies the
 * list for the admin). Every session of a suspended account was revoked, so a person can only come back through a
 * sign-in, which passes here.
 */
@Component
class AccountStanding {

    private final UserRepository users;
    private final Clock clock;

    AccountStanding(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    /** @return the user as it stands now: an expired suspension is lifted first */
    User current(User user) {
        if (user.getStatus() == UserStatus.SUSPENDED && user.getSuspendedUntil() != null
                && !user.getSuspendedUntil().isAfter(clock.instant())) {
            users.restoreAccess(user.getId());
            return users.findById(user.getId()).orElse(user);
        }
        return user;
    }

    /** @return the reason this account cannot sign in, or null when it can */
    AuthErrorCode blockedBy(User user) {
        return switch (user.getStatus()) {
            case ACTIVE -> null;
            case BANNED -> AuthErrorCode.ACCOUNT_BANNED;
            case SUSPENDED -> AuthErrorCode.ACCOUNT_SUSPENDED;
            case DELETING -> AuthErrorCode.INVALID_CREDENTIALS;   // being deleted: as good as gone
        };
    }
}
