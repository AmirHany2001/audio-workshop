package com.split.identity;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Both are POST: a GET link would be "clicked" by mail scanners and link previews and would use the token up.
 * The page in the frontend opens from the e-mail link, reads the token and posts it here.
 */
@RestController
@RequestMapping("/api/v1/auth")
class EmailVerificationController {

    private final EmailVerificationService verification;

    EmailVerificationController(EmailVerificationService verification) {
        this.verification = verification;
    }

    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verify(@Valid @RequestBody VerifyEmailRequest request) {
        verification.verify(request.token());
    }

    @PostMapping("/verify-email/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resend(@Valid @RequestBody ResendVerificationRequest request) {
        verification.resend(request.email());
    }
}
