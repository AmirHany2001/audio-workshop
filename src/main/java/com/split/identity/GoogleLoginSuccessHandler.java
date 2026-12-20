package com.split.identity;

import com.split.config.AppProperties;
import com.split.user.User;
import com.split.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Google confirmed who the person is. We turn that into OUR session: the same refresh cookie a password login gives.
 * Five rules, in this order (the security reasoning is in docs/backend-design.md E7):
 * 1 an e-mail Google does not call verified is refused; 2 a known google_sub signs in; 3 a VERIFIED account with the
 * same e-mail gets Google attached; 4 an UNVERIFIED account with that e-mail is never linked (pre-hijack defence): the
 * person goes through the sign-up step and the old account is replaced there; 5 no account: the sign-up step
 * (invite code and consent, POST /auth/google/invite).
 *
 * The browser is redirected to the frontend with a status in the query and NO token: tokens in a URL end up in
 * history, logs and Referer headers. The frontend then calls POST /auth/refresh (cookie) to get its access token.
 */
@Component
@ConditionalOnExpression("!'${app.google.client-id:}'.isBlank()")
class GoogleLoginSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(GoogleLoginSuccessHandler.class);

    private final UserRepository users;
    private final RefreshTokenService refreshTokens;
    private final RefreshCookieFactory cookies;
    private final RegistrationSettings settings;
    private final GoogleSignupTokens signupTokens;
    private final GoogleSignupCookieFactory signupCookies;
    private final BannedEmails banned;
    private final AccountStanding standing;
    private final String callbackUrl;

    GoogleLoginSuccessHandler(UserRepository users, RefreshTokenService refreshTokens, RefreshCookieFactory cookies,
            RegistrationSettings settings, GoogleSignupTokens signupTokens, GoogleSignupCookieFactory signupCookies,
            AppProperties properties, BannedEmails banned, AccountStanding standing) {
        this.banned = banned;
        this.standing = standing;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
        this.settings = settings;
        this.signupTokens = signupTokens;
        this.signupCookies = signupCookies;
        this.callbackUrl = GoogleOAuthConfig.trimSlash(properties.google().frontendBaseUrl()) + "/auth/callback";
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException {
        try {
            response.sendRedirect(callbackUrl + "?" + decide(response, authentication));
        } finally {
            // No OAuth login may linger: destroy the session and the SecurityContext. Our own refresh cookie is
            // the only thing that stays.
            new SecurityContextLogoutHandler().logout(request, response, authentication);
        }
    }

    /** @return the query string for the frontend: "status=ok", "status=...required" or "error=CODE" */
    private String decide(HttpServletResponse response, Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof OidcUser oidc) || oidc.getSubject() == null) {
            log.warn("Google login: the principal is not an OIDC user");
            return "error=GOOGLE_LOGIN_FAILED";
        }
        String email = oidc.getEmail();
        // Rule 1: an address Google itself does not vouch for proves nothing. Nothing is created or linked.
        if (email == null || email.isBlank() || !Boolean.TRUE.equals(oidc.getEmailVerified())) {
            return "error=GOOGLE_EMAIL_UNVERIFIED";
        }

        // The administrator's ban list covers every way in, so it is checked before anything is created or linked.
        if (banned.isBanned(email)) {
            return "error=ACCOUNT_BANNED";
        }

        // Rule 2: the Google account is already known (matched by the stable "sub", never by e-mail).
        User bySub = users.findByGoogleSub(oidc.getSubject()).orElse(null);
        if (bySub != null) {
            return signIn(response, bySub);
        }

        User sameEmail = users.findByEmailIgnoreCase(email).orElse(null);
        if (sameEmail != null && sameEmail.getEmailVerifiedAt() != null) {
            // Rule 3: both sides proved the address, so it is the same person: attach Google to the account.
            sameEmail = standing.current(sameEmail);
            AuthErrorCode blocked = standing.blockedBy(sameEmail);
            if (blocked != null) {
                return "error=" + (blocked == AuthErrorCode.ACCOUNT_BANNED ? "ACCOUNT_BANNED" : "ACCOUNT_SUSPENDED");
            }
            try {
                if (users.linkGoogle(sameEmail.getId(), oidc.getSubject()) == 0) {
                    return "error=GOOGLE_LINK_CONFLICT";   // it already has another Google account attached
                }
            } catch (DataIntegrityViolationException e) {
                return "error=GOOGLE_LINK_CONFLICT";
            }
            log.info("Google account linked to user {}", sameEmail.getId());
            return signIn(response, sameEmail);
        }

        // Rule 4 (an unverified account holds the address) and rule 5 (no account) look the same from here: a NEW
        // account must be created, which needs an invite code and consent. An unverified old account is replaced
        // only at that step (GoogleAccountCreator), never linked: whoever registered it never proved the address.
        RegistrationMode mode = settings.current();
        if (mode == RegistrationMode.CLOSED) {
            return "error=REGISTRATION_CLOSED";
        }
        response.addHeader(HttpHeaders.SET_COOKIE,
                signupCookies.issue(signupTokens.issue(oidc.getSubject(), email)));
        return mode == RegistrationMode.INVITE_ONLY ? "status=invite_required" : "status=terms_required";
    }

    private String signIn(HttpServletResponse response, User user) {
        user = standing.current(user);
        AuthErrorCode blocked = standing.blockedBy(user);
        if (blocked != null) {
            return "error=" + (blocked == AuthErrorCode.ACCOUNT_BANNED ? "ACCOUNT_BANNED" : "ACCOUNT_SUSPENDED");
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookies.issue(refreshTokens.start(user)));
        return "status=ok";
    }
}
