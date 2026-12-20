package com.split.identity;

import com.split.platform.ApiException;
import com.split.user.Role;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The two short database transactions of an account deletion. The slow part (storage) runs between them, with none open. */
@Service
class AccountDeletionSteps {

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    AccountDeletionSteps(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
            Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Checks the confirmation, then closes the account: status DELETING (so no sign-in, no new access token, no
     * edits) and every refresh token revoked. The user row is locked, so two deletions of the same account queue.
     */
    @Transactional
    void begin(long userId, String confirmation) {
        User user = users.lockById(userId).orElseThrow(() -> new ApiException(
                com.split.platform.CommonErrorCode.UNAUTHENTICATED));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(com.split.platform.CommonErrorCode.UNAUTHENTICATED);
        }
        if (!confirms(user, confirmation)) {
            throw new ApiException(AuthErrorCode.DELETE_CONFIRMATION_INVALID);
        }
        if (user.getRole() == Role.ADMIN && users.countByRoleAndStatus(Role.ADMIN, UserStatus.ACTIVE) <= 1) {
            throw new ApiException(AuthErrorCode.LAST_ADMIN);
        }
        users.markDeleting(userId);
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    /** Same closing as {@link #begin}, for the administrator: no confirmation, any account that is not already going. */
    @Transactional
    void beginByAdmin(long userId) {
        User user = users.lockById(userId).orElseThrow(() -> new ApiException(AuthErrorCode.USER_NOT_FOUND));
        if (user.getStatus() == UserStatus.DELETING || user.getRole() == Role.ADMIN) {
            throw new ApiException(AuthErrorCode.USER_NOT_FOUND);
        }
        users.markDeleting(userId);
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    /** The last step: the row and, through ON DELETE CASCADE, everything of the user in the database. */
    @Transactional
    void removeRow(long userId) {
        users.deleteById(userId);
    }

    private boolean confirms(User user, String confirmation) {
        String hash = user.getPasswordHash();
        if (hash != null) {
            // bcrypt reads at most 72 bytes: a longer text cannot be a real password.
            return confirmation.getBytes(StandardCharsets.UTF_8).length <= 72 && passwordEncoder.matches(confirmation, hash);
        }
        return user.getEmail().equalsIgnoreCase(confirmation.strip());
    }
}
