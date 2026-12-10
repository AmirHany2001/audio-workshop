package com.split.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.validation.ConstraintViolation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception into the one ApiError shape, in the language of the request.
 * It extends ResponseEntityExceptionHandler so Spring's own errors (bad JSON, wrong method, no route)
 * use the same shape. Exceptions thrown by security filters never reach this class (they run before MVC).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String INVALID_FIELD_KEY = "validation.invalid";

    private final MessageSource messageSource;

    public GlobalExceptionHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    /** Our own known failures, thrown by application code. */
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApi(ApiException ex) {
        ErrorCode code = ex.getErrorCode();
        log.warn("API error {} requestId={}", code.code(), requestId());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(code.status());
        if (ex instanceof TooManyRequestsException limited) {
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf(limited.getRetryAfterSeconds()));
        }
        return response.body(body(code, ex.getArgs(), List.of()));
    }

    /** Anything unexpected: log the details here, tell the client nothing about them. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("Unexpected error requestId={}", requestId(), ex);
        CommonErrorCode code = CommonErrorCode.INTERNAL_ERROR;
        return ResponseEntity.status(code.status()).body(body(code, null, List.of()));
    }

    /** DTO validation: @Valid on a @RequestBody failed. Many fields can fail at once. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiError.FieldError> fields = new ArrayList<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> fields.add(toField(e.getField(), e)));
        return validationResponse(headers, fields);
    }

    /** Validation of @RequestParam, @PathVariable and similar parameters. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiError.FieldError> fields = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String parameter = result.getMethodParameter().getParameterName();
            if (result instanceof ParameterErrors errors) {
                errors.getFieldErrors().forEach(e -> fields.add(toField(e.getField(), e)));
            } else {
                result.getResolvableErrors().forEach(e -> {
                    ConstraintViolation<?> violation = result.unwrap(e, ConstraintViolation.class);
                    fields.add(toField(parameter, e.getDefaultMessage(),
                            violation == null ? null : attributeArgs(violation.getConstraintDescriptor().getAttributes())));
                });
            }
        }
        return validationResponse(headers, fields);
    }

    /** Every other error Spring raises itself (bad JSON, wrong method, no route, too large...). */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object ignoredBody, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        CommonErrorCode code = switch (status.value()) {
            case 400 -> CommonErrorCode.MALFORMED_REQUEST;
            case 404 -> CommonErrorCode.NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> CommonErrorCode.NOT_ACCEPTABLE;
            case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> CommonErrorCode.INTERNAL_ERROR;
        };
        if (status.is5xxServerError()) {
            log.error("Framework error {} requestId={}", status.value(), requestId(), ex);
        } else {
            log.debug("Framework error {} requestId={}: {}", status.value(), requestId(), ex.getMessage());
        }
        return ResponseEntity.status(status).headers(headers).body(body(code, null, List.of()));
    }

    private ResponseEntity<Object> validationResponse(HttpHeaders headers, List<ApiError.FieldError> fields) {
        CommonErrorCode code = CommonErrorCode.VALIDATION_FAILED;
        return ResponseEntity.status(code.status()).headers(headers).body(body(code, null, fields));
    }

    private ApiError body(ErrorCode code, Object[] args, List<ApiError.FieldError> fields) {
        return new ApiError(code.code(), message(code.messageKey(), args), requestId(), fields);
    }

    /** The annotation message is a key (for example validation.required), not English text. */
    private ApiError.FieldError toField(String field, ObjectError error) {
        Object[] args = null;
        if (error.contains(ConstraintViolation.class)) {
            args = attributeArgs(error.unwrap(ConstraintViolation.class).getConstraintDescriptor().getAttributes());
        }
        return toField(field, error.getDefaultMessage(), args);
    }

    private ApiError.FieldError toField(String field, String message, Object[] args) {
        String key = message == null || message.contains(" ") ? INVALID_FIELD_KEY : message;
        return new ApiError.FieldError(field, key, message(key, args));
    }

    /** Constraint numbers (min, max, value) become {0}, {1}... in the message, so "at least {0}" works. */
    private static Object[] attributeArgs(java.util.Map<String, Object> attributes) {
        List<Object> values = new ArrayList<>();
        for (String name : List.of("min", "max", "value")) {
            if (attributes.containsKey(name)) {
                values.add(attributes.get(name));
            }
        }
        return values.toArray();
    }

    private String message(String key, Object[] args) {
        Locale locale = LocaleContextHolder.getLocale();
        return messageSource.getMessage(key, args, key, locale);
    }

    private static String requestId() {
        return MDC.get(RequestIdFilter.MDC_KEY);
    }
}
