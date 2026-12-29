// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import io.github.jaeseongs95.commons.database.JdbcUrlPassword;

/** A JDBC URL that holds no password: the password stays in the file the link points at ({@link JdbcUrlPassword}). Null is for {@code @NotNull}. */
@Documented
@Constraint(validatedBy = NoUrlPassword.Check.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoUrlPassword {
    String message() default "must not carry a password";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** The check of {@link NoUrlPassword}. */
    final class Check implements ConstraintValidator<NoUrlPassword, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return !JdbcUrlPassword.carriedBy(value);
        }
    }
}
