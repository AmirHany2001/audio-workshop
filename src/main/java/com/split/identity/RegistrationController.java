package com.split.identity;

import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class RegistrationController {

    private final RegistrationService registration;
    private final RegistrationSettings settings;

    RegistrationController(RegistrationService registration, RegistrationSettings settings) {
        this.registration = registration;
        this.settings = settings;
    }

    /** The Locale was chosen by ApiLocaleResolver (ar or en); it becomes the user's saved language. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    RegisterResponse register(@Valid @RequestBody RegisterRequest request, Locale locale) {
        String language = "ar".equals(locale.getLanguage()) ? "ar" : "en";
        return registration.register(request, language);
    }

    /** Public on purpose: the sign-up page shows the invite step only while the mode is INVITE_ONLY. */
    @org.springframework.web.bind.annotation.GetMapping("/registration-mode")
    RegistrationModeResponse mode() {
        return new RegistrationModeResponse(settings.current());
    }
}
