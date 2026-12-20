package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import com.split.platform.TooManyRequestsException;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * A signed-in person changes their own password. Not @Transactional on purpose (like LoginService): BCrypt is slow,
 * and a wrong-password count must stay saved even though this method then throws.
 *
 * A wrong current password counts toward the same lock as a wrong sign-in password. Without that, someone holding a
 * stolen access token (15 minutes) could guess the password here for free. Every session of the account is signed
 * out afterwards, this device too: the person signs in again with the new password.
 */
@Service
class PasswordChangeService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttempts attempts;
    private final PasswordResetApplier applier;

    PasswordChangeService(UserRepository users, PasswordEncoder passwordEncoder, LoginAttempts attempts,
            PasswordResetApplier applier) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.attempts = attempts;
        this.applier = applier;
    }

    void change(long userId, String currentPassword, String newPassword) {
        User user = users.findById(userId).orElseThrow(() -> new ApiException(CommonErrorCode.UNAUTHENTICATED));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(CommonErrorCode.UNAUTHENTICATED);
        }
        Duration locked = attempts.lockRemaining(user.getEmail(), user).orElse(null);
        if (locked != null) {
            throw new TooManyRequestsException(AuthErrorCode.TOO_MANY_ATTEMPTS, locked.toSeconds() + 1);
        }
        String hash = user.getPasswordHash();
        if (hash == null) {
            throw new ApiException(AuthErrorCode.NO_PASSWORD);
        }
        boolean matches = currentPassword.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES
                && passwordEncoder.matches(currentPassword, hash);
        if (!matches) {
            attempts.recordFailure(user.getEmail(), user);   // saved before the exception below
            throw new ApiException(AuthErrorCode.CURRENT_PASSWORD_INVALID);
        }
        attempts.recordSuccess(user);
        if (newPassword.equals(currentPassword)) {
            throw new ApiException(AuthErrorCode.PASSWORD_UNCHANGED);
        }
        applier.replacePassword(userId, passwordEncoder.encode(newPassword));
    }
}
