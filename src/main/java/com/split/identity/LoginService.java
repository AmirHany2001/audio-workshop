package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.TooManyRequestsException;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Checks an email and password and issues tokens. Not @Transactional on purpose: the failed-attempt counter is
 * written by its own small transaction and must stay saved even though this method then throws the 401.
 *
 * Every path that reaches the password check does exactly one BCrypt comparison, also for an unknown email or an
 * account without a password (it compares against a dummy hash). Otherwise the response time would show which
 * emails exist. An unverified address cannot sign in (said only after the password is right).
 */
@Service
public class LoginService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService tokens;
    private final RefreshTokenService refreshTokens;
    private final LoginAttempts attempts;
    /** A real hash made with the configured strength, so the dummy check costs the same as a real one. */
    private final String dummyHash;

    LoginService(UserRepository users, PasswordEncoder passwordEncoder, AccessTokenService tokens,
            RefreshTokenService refreshTokens, LoginAttempts attempts) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.attempts = attempts;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing-only");
    }

    LoginResult login(LoginRequest request) {
        String email = request.email().trim();
        User user = users.findByEmailIgnoreCase(email).orElse(null);

        // Locked: answer at once, without checking the password (a correct one must not unlock it).
        // Same answer for an email that does not exist but has failed too often.
        Duration locked = attempts.lockRemaining(email, user).orElse(null);
        if (locked != null) {
            throw new TooManyRequestsException(AuthErrorCode.TOO_MANY_ATTEMPTS, locked.toSeconds() + 1);
        }

        if (!passwordMatches(request.password(), user)) {
            attempts.recordFailure(email, user);   // saved before the exception below
            throw new ApiException(AuthErrorCode.INVALID_CREDENTIALS);
        }
        attempts.recordSuccess(user);
        // Only said after the password is right, so it cannot be used to discover which emails exist.
        if (user.getStatus() == UserStatus.DELETING) {
            throw new ApiException(AuthErrorCode.INVALID_CREDENTIALS);   // being deleted: as good as gone
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(AuthErrorCode.ACCOUNT_SUSPENDED);
        }
        if (user.getEmailVerifiedAt() == null) {
            throw new ApiException(AuthErrorCode.EMAIL_NOT_VERIFIED);
        }
        return new LoginResult(TokenResponse.bearer(tokens.issue(user)), refreshTokens.start(user, request.remember()));
    }

    /**
     * True only for an existing account with a password that matches. Unknown email, wrong password and an account
     * without a password (Google only) all end in false after the same amount of work.
     */
    private boolean passwordMatches(String password, User user) {
        if (tooLongForBcrypt(password)) {
            return false;   // cannot be a real password; says nothing about the account, so it may return early
        }
        String hash = user == null ? null : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(password, hash != null ? hash : dummyHash);
        return hash != null && matches;
    }

    private static boolean tooLongForBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
    }
}
