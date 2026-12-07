package com.split.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.slf4j.MDC;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.LocaleResolver;
import tools.jackson.databind.ObjectMapper;

/**
 * Writes the standard error JSON by hand. Security filters run before Spring MVC, so GlobalExceptionHandler
 * never sees their errors; this class gives them the same shape and the same translated messages.
 */
@Component
public class ApiErrorWriter {

    private final MessageSource messageSource;
    private final LocaleResolver localeResolver;
    private final ObjectMapper objectMapper;

    ApiErrorWriter(MessageSource messageSource, LocaleResolver localeResolver, ObjectMapper objectMapper) {
        this.messageSource = messageSource;
        this.localeResolver = localeResolver;
        this.objectMapper = objectMapper;
    }

    public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code) throws IOException {
        // DispatcherServlet has not run yet, so the locale is not set for this thread: ask the resolver directly.
        Locale locale = localeResolver.resolveLocale(request);
        String message = messageSource.getMessage(code.messageKey(), null, code.messageKey(), locale);
        ApiError body = new ApiError(code.code(), message, MDC.get(RequestIdFilter.MDC_KEY), List.of());

        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), body);
    }
}
