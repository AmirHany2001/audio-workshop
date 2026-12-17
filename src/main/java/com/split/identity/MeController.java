package com.split.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final MeService me;

    MeController(MeService me) {
        this.me = me;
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
}
