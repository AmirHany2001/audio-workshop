package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The second step of a first Google sign-in. The pending cookie is attached by the browser by itself, so like refresh
 * it needs the custom header (see RefreshController for why that stops cross-site requests).
 */
@RestController
@RequestMapping("/api/v1/auth/google")
class GoogleSignupController {

    private final GoogleSignupService signup;
    private final RefreshCookieFactory refreshCookies;
    private final GoogleSignupCookieFactory signupCookies;

    GoogleSignupController(GoogleSignupService signup, RefreshCookieFactory refreshCookies,
            GoogleSignupCookieFactory signupCookies) {
        this.signup = signup;
        this.refreshCookies = refreshCookies;
        this.signupCookies = signupCookies;
    }

    @PostMapping("/invite")
    ResponseEntity<TokenResponse> complete(
            @RequestHeader(value = RefreshController.CSRF_HEADER, required = false) String marker,
            @CookieValue(name = GoogleSignupCookieFactory.NAME, required = false) String pending,
            @Valid @RequestBody GoogleInviteRequest request, Locale locale) {
        if (!RefreshController.CSRF_VALUE.equals(marker)) {
            throw new ApiException(CommonErrorCode.FORBIDDEN);
        }
        String language = "ar".equals(locale.getLanguage()) ? "ar" : "en";
        LoginResult result = signup.complete(pending, request, language);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookies.issue(result.refresh()))
                .header(HttpHeaders.SET_COOKIE, signupCookies.clear())   // it works once
                .body(result.body());
    }
}
