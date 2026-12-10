package com.split.identity;

import com.split.mail.MailMessage;
import com.split.user.User;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * The text of the account e-mails, in the language saved on the user. A mail is sent from a background thread, so
 * there is no request (and no Accept-Language) to read: the saved preference is the only source.
 */
@Component
class AccountMailTemplates {

    private final MessageSource messages;

    AccountMailTemplates(MessageSource messages) {
        this.messages = messages;
    }

    MailMessage verify(User user, String link) {
        return build(user, "mail.verify", link);
    }

    MailMessage reset(User user, String link) {
        return build(user, "mail.reset", link);
    }

    MailMessage accountExists(User user, String loginUrl) {
        return build(user, "mail.exists", loginUrl);
    }

    private MailMessage build(User user, String keyPrefix, String link) {
        Locale locale = Locale.forLanguageTag(user.getPreferredLanguage());
        String subject = messages.getMessage(keyPrefix + ".subject", null, locale);
        String text = messages.getMessage(keyPrefix + ".body", new Object[] {link}, locale);
        return new MailMessage(user.getEmail(), subject, text);
    }
}
