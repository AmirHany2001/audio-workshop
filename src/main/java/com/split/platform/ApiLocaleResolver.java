package com.split.platform;

import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

/**
 * Picks the language of a request from the Accept-Language header, limited to Arabic and English.
 * Anything else (or no header) gives English. The bean name must be "localeResolver" for Spring MVC to use it.
 * Later (task S1-8) the saved user preference will be checked first.
 */
@Component("localeResolver")
public class ApiLocaleResolver extends AcceptHeaderLocaleResolver {

    public ApiLocaleResolver() {
        setSupportedLocales(List.of(Locale.ENGLISH, Locale.of("ar")));
        setDefaultLocale(Locale.ENGLISH);
    }
}
