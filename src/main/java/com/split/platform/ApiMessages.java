package com.split.platform;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * Builds {@link ApiMessage} answers. The language is the one ApiLocaleResolver picked from Accept-Language (the same
 * rule the error messages use), so a success message and an error message of one request are in the same language.
 */
@Component
public class ApiMessages {

    private final MessageSource messages;

    ApiMessages(MessageSource messages) {
        this.messages = messages;
    }

    /** @param code stable machine-readable code, never translated; @param messageKey key in messages*.properties */
    public ApiMessage of(String code, String messageKey, Object... args) {
        return new ApiMessage(code, messages.getMessage(messageKey, args, LocaleContextHolder.getLocale()));
    }
}
