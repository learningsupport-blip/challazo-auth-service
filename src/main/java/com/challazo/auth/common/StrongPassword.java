package com.challazo.auth.common;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * At least 8 characters with at least one letter and one number (challazo-backend's
 * validate_password_strength). Null is left to {@code @NotNull}.
 */
@Documented
@Constraint(validatedBy = StrongPassword.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {

    String message() default "Password must be at least 8 characters";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<StrongPassword, String> {

        /** What is wrong with the password, or null when it is fine. */
        public static String problem(String value) {
            if (value.length() < 8) {
                return "Password must be at least 8 characters";
            }
            if (!value.matches(".*[A-Za-z].*") || !value.matches(".*\\d.*")) {
                return "Password must contain at least 1 letter and 1 number";
            }
            if (value.length() > 128) {
                return "Password must be at most 128 characters";
            }
            return null;
        }

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null) {
                return true;
            }
            String message = problem(value);
            if (message == null) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(message).addConstraintViolation();
            return false;
        }
    }
}
