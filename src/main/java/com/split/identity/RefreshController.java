package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Refresh and logout. Both are authenticated by the refresh cookie, which the browser attaches by itself, so they
 * are the endpoints a cross-site attacker would aim at (CSRF). Two defenses: the cookie is SameSite=Lax, and these
 * endpoints require a custom header. A custom header cannot be sent cross-site without a CORS preflight, and our
 * CORS rules refuse the preflight from any origin that is not on the allowlist.
 */
@RestController
@RequestMapping("/api/v1/auth")
class RefreshController {

    static final String CSRF_HEADER = "X-Requested-With";
    static final String CSRF_VALUE = "audio-workshop";

    private final RefreshTokenService refreshTokens;
    private final RefreshCookieFactory cookies;

    RefreshController(RefreshTokenService refreshTokens, RefreshCookieFactory cookies) {
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
    }

    @PostMapping("/refresh")
    ResponseEntity<TokenResponse> refresh(
            @RequestHeader(value = CSRF_HEADER, required = false) String marker,
            @CookieValue(name = RefreshCookieFactory.NAME, required = false) String refreshToken) {
        requireMarker(marker);
        RefreshResult result = refreshTokens.rotate(refreshToken);
        // The transaction has already committed here, so a family revoked for reuse stays revoked.
        return switch (result) {
            case RefreshResult.Rotated rotated -> ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, cookies.issue(rotated.refresh()))
                    .body(TokenResponse.bearer(rotated.accessToken()));
            case RefreshResult.Rejected rejected -> throw new ApiException(
                    rejected.reason() == RefreshResult.Reason.REUSED
                            ? AuthErrorCode.REFRESH_REUSED
                            : AuthErrorCode.REFRESH_INVALID);
        };
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(
            @RequestHeader(value = CSRF_HEADER, required = false) String marker,
            @CookieValue(name = RefreshCookieFactory.NAME, required = false) String refreshToken) {
        requireMarker(marker);
        refreshTokens.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.clear())
                .build();
    }

    private static void requireMarker(String marker) {
        if (!CSRF_VALUE.equals(marker)) {
            throw new ApiException(CommonErrorCode.FORBIDDEN);
        }
    }
}
