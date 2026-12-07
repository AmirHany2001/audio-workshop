package com.split.platform;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * The text may take at most {@code value} bytes in UTF-8. Used for passwords: BCrypt ignores everything after
 * 72 bytes, and an Arabic letter takes 2 bytes, so counting characters would be wrong.
 */
@Documented
@Constraint(validatedBy = Utf8MaxBytesValidator.class)
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE})
@Retention(RUNTIME)
public @interface Utf8MaxBytes {

    int value();

    String message() default "validation.too-long";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
