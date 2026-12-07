package com.split.identity;

import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Checks an email and password and issues an access token. Not @Transactional: it only reads.
 * Failed-attempt counting and lockout arrive in S1-5, the email-verified rule in S1-6.
 */
@Service
public class LoginService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService tokens;
    private final RefreshTokenService refreshTokens;

    LoginService(UserRepository users, PasswordEncoder passwordEncoder, AccessTokenService tokens,
            RefreshTokenService refreshTokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
    }

    LoginResult login(LoginRequest request) {
        User user = users.findByEmailIgnoreCase(request.email().trim()).orElseThrow(LoginService::invalid);

        // Unknown email, wrong password and an account without a password (Google only) all give ONE answer.
        String hash = user.getPasswordHash();
        if (hash == null || tooLongForBcrypt(request.password()) || !passwordEncoder.matches(request.password(), hash)) {
            throw invalid();
        }
        // Only said after the password is right, so it cannot be used to discover which emails exist.
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(AuthErrorCode.ACCOUNT_SUSPENDED);
        }
        return new LoginResult(TokenResponse.bearer(tokens.issue(user)), refreshTokens.start(user));
    }

    private static boolean tooLongForBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;   // cannot be a real password
    }

    private static ApiException invalid() {
        return new ApiException(AuthErrorCode.INVALID_CREDENTIALS);
    }
}
