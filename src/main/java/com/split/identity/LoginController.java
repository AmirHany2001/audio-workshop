package com.split.identity;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class LoginController {

    private final LoginService login;
    private final RefreshCookieFactory cookies;

    LoginController(LoginService login, RefreshCookieFactory cookies) {
        this.login = login;
        this.cookies = cookies;
    }

    /** The access token goes in the body (kept in memory by the client); the refresh token goes in a cookie. */
    @PostMapping("/login")
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        LoginResult result = login.login(request);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.issue(result.refresh()))
                .body(result.body());
    }
}
