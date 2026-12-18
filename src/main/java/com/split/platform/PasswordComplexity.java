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
 * A new password must contain an upper-case letter (A-Z), a lower-case letter (a-z), a digit (0-9) and a special
 * character (any other printable ASCII character: a space or a symbol). Letters of other alphabets are refused by a separate
 * rule (see @Pattern on the request classes): a password is always English letters, digits and symbols. The same four
 * rules are shown live on the sign-up page, so the two lists must stay identical. Not applied to login: an old
 * password must still work.
 */
@Documented
@Constraint(validatedBy = PasswordComplexityValidator.class)
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE})
@Retention(RUNTIME)
public @interface PasswordComplexity {

    String message() default "validation.password-weak";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
