package com.split.identity;

import com.split.config.AppProperties;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Google confirmed who the person is. We turn that into OUR session: the same refresh cookie a password login gives.
 * S1-9 handles one case: a user that already has this google_sub. (Linking an existing account, creating a new one
 * with an invite code, and unverified e-mails come in S1-10; until then they end at an error code.)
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
    private final String callbackUrl;

    GoogleLoginSuccessHandler(UserRepository users, RefreshTokenService refreshTokens, RefreshCookieFactory cookies,
            AppProperties properties) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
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

    /** @return the query string for the frontend: "status=ok" or "error=CODE" */
    private String decide(HttpServletResponse response, Authentication authentication) {
        if (!(authentication.getPrincipal() instanceof OidcUser oidc) || oidc.getSubject() == null) {
            log.warn("Google login: the principal is not an OIDC user");
            return "error=GOOGLE_LOGIN_FAILED";
        }
        User user = users.findByGoogleSub(oidc.getSubject()).orElse(null);
        if (user == null) {
            return "error=GOOGLE_ACCOUNT_NOT_FOUND";   // S1-10 replaces this with linking and the invite step
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            return "error=ACCOUNT_SUSPENDED";
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookies.issue(refreshTokens.start(user)));
        return "status=ok";
    }
}
