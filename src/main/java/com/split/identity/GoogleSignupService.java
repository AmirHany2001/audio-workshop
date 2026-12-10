package com.split.identity;

import com.split.platform.ApiException;
import com.split.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Not @Transactional (like RegistrationService): the database work is GoogleAccountCreator's one transaction. */
@Service
class GoogleSignupService {

    private static final Logger log = LoggerFactory.getLogger(GoogleSignupService.class);

    private final GoogleSignupTokens signupTokens;
    private final RegistrationSettings settings;
    private final GoogleAccountCreator creator;
    private final RefreshTokenService refreshTokens;
    private final AccessTokenService accessTokens;

    GoogleSignupService(GoogleSignupTokens signupTokens, RegistrationSettings settings, GoogleAccountCreator creator,
            RefreshTokenService refreshTokens, AccessTokenService accessTokens) {
        this.signupTokens = signupTokens;
        this.settings = settings;
        this.creator = creator;
        this.refreshTokens = refreshTokens;
        this.accessTokens = accessTokens;
    }

    LoginResult complete(String pendingCookie, GoogleInviteRequest request, String language) {
        GoogleSignup signup = signupTokens.parse(pendingCookie)
                .orElseThrow(() -> new ApiException(AuthErrorCode.GOOGLE_SIGNUP_INVALID));

        RegistrationMode mode = settings.current();
        if (mode == RegistrationMode.CLOSED) {
            throw new ApiException(AuthErrorCode.REGISTRATION_CLOSED);
        }
        String inviteCode = request.inviteCode();
        if (mode == RegistrationMode.INVITE_ONLY && (inviteCode == null || inviteCode.isBlank())) {
            throw new ApiException(AuthErrorCode.INVITE_INVALID);
        }

        User user;
        try {
            user = creator.create(signup, language, mode, inviteCode);
        } catch (DataIntegrityViolationException e) {
            // Two requests with the same cookie finished at the same moment; the unique indexes let one win.
            // The loser's transaction is rolled back, so its invite use is given back.
            log.info("Google sign-up lost a race with another request");
            throw new ApiException(AuthErrorCode.GOOGLE_SIGNUP_INVALID);
        }
        return new LoginResult(TokenResponse.bearer(accessTokens.issue(user)), refreshTokens.start(user));
    }
}
