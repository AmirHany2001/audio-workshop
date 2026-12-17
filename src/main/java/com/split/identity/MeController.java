package com.split.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final MeService me;
    private final AccountDeletionService deletion;

    MeController(MeService me, AccountDeletionService deletion) {
        this.me = me;
        this.deletion = deletion;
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
