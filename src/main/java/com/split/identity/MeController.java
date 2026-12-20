package com.split.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final MeService me;
    private final AccountDeletionService deletion;
    private final PasswordChangeService passwordChange;
    private final RefreshCookieFactory cookies;

    MeController(MeService me, AccountDeletionService deletion, PasswordChangeService passwordChange,
            RefreshCookieFactory cookies) {
        this.me = me;
        this.deletion = deletion;
        this.passwordChange = passwordChange;
        this.cookies = cookies;
    }

    /**
     * Changes the password of the signed-in account. 204, and every session is signed out (this device too): the
     * answer clears the refresh cookie and the page asks the person to sign in with the new password.
     */
    @PostMapping("/password")
    ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthUser principal,
            @Valid @RequestBody ChangePasswordRequest request) {
        passwordChange.change(principal.id(), request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build();
    }

    /** Signs the account out on every device (revokes all refresh tokens) and clears this browser's cookie. */
    @PostMapping("/logout-all")
    ResponseEntity<Void> logoutAll(@AuthenticationPrincipal AuthUser principal) {
        me.signOutEverywhere(principal.id());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build();
    }

    /**
     * Saves the language the user picked. It decides the language of e-mails and where a new device starts. It does
     * NOT decide the language of API errors: those follow the Accept-Language header, which the frontend sets from
     * the language switch, so the page and the errors always agree.
     */
    @PatchMapping
    MeResponse update(@AuthenticationPrincipal AuthUser principal, @Valid @RequestBody UpdateMeRequest request) {
        return me.update(principal.id(), request.preferredLanguage());
    }

    /** The principal was put in the SecurityContext by JwtAuthenticationFilter for this request only. */
    @GetMapping
    MeResponse me(@AuthenticationPrincipal AuthUser principal) {
        return me.get(principal.id());
    }

    /**
     * Deletes the account and all its data, for good. The body carries the confirmation (the password, or the
     * e-mail address of a Google-only account). 204: nothing to return, the account no longer exists.
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal AuthUser principal, @Valid @RequestBody DeleteAccountRequest request) {
        deletion.delete(principal.id(), request.confirmation());
    }
}
