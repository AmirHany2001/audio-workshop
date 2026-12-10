package com.split.identity;

import com.split.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Something went wrong on the way (the user pressed Cancel at Google, the state did not match, the code exchange
 * failed). The browser goes back to the frontend with a stable error code. The log gets the OAuth error code only:
 * never the code, the state, a token or the exception message (which can contain provider details).
 */
@Component
@ConditionalOnExpression("!'${app.google.client-id:}'.isBlank()")
class GoogleLoginFailureHandler implements AuthenticationFailureHandler {

    private static final Logger log = LoggerFactory.getLogger(GoogleLoginFailureHandler.class);

    private final String callbackUrl;

    GoogleLoginFailureHandler(AppProperties properties) {
        this.callbackUrl = GoogleOAuthConfig.trimSlash(properties.google().frontendBaseUrl()) + "/auth/callback";
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        String oauthError = exception instanceof OAuth2AuthenticationException oauth
                ? oauth.getError().getErrorCode() : exception.getClass().getSimpleName();
        log.warn("Google login failed: {}", oauthError);
        String code = "access_denied".equals(oauthError) ? "GOOGLE_ACCESS_DENIED" : "GOOGLE_LOGIN_FAILED";
        try {
            response.sendRedirect(callbackUrl + "?error=" + code);
        } finally {
            new SecurityContextLogoutHandler().logout(request, response, null);
        }
    }
}
