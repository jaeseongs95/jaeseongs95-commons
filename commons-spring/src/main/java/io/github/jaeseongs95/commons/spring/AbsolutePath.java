// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.file.Path;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import org.jspecify.annotations.Nullable;

/** A path that is absolute: a relative one means another place for every working folder. Null is for {@code @NotNull}. */
@Documented
@Constraint(validatedBy = AbsolutePath.Check.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface AbsolutePath {
    String message() default "must be an absolute path";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** The check of {@link AbsolutePath}. */
    final class Check implements ConstraintValidator<AbsolutePath, Path> {
        @Override
        public boolean isValid(@Nullable Path value, ConstraintValidatorContext context) {
            return value == null || value.isAbsolute();
        }
    }
}
