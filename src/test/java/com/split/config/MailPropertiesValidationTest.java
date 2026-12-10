package com.split.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

/** Choosing Resend without a key must stop the startup, not fail later when the first mail is sent. */
class MailPropertiesValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private AppProperties.Mail mail(AppProperties.MailProvider provider, String key) {
        return new AppProperties.Mail(provider, "no-reply@example.test", "https://app.example.test", key,
                "https://api.resend.com", 60, true);
    }

    @Test
    void resendWithoutKeyIsRejected() {
        assertThat(validator.validate(mail(AppProperties.MailProvider.RESEND, null))).isNotEmpty();
        assertThat(validator.validate(mail(AppProperties.MailProvider.RESEND, " "))).isNotEmpty();
    }

    @Test
    void noneAndSmtpNeedNoKeyAndResendWithKeyIsAccepted() {
        assertThat(validator.validate(mail(AppProperties.MailProvider.NONE, null))).isEmpty();
        assertThat(validator.validate(mail(AppProperties.MailProvider.SMTP, null))).isEmpty();
        assertThat(validator.validate(mail(AppProperties.MailProvider.RESEND, "re_key"))).isEmpty();
    }

    @Test
    void toStringDoesNotPrintTheKey() {
        assertThat(mail(AppProperties.MailProvider.RESEND, "re_super_secret").toString()).doesNotContain("re_super");
    }
}
