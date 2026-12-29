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

/**
 * A path that is absolute according to {@link Path#isAbsolute()}: a relative one means another place for every working folder. Null is for {@code @NotNull}.
 *
 * <p>Note that {@link Path#isAbsolute()} follows the platform's path rules, which on Windows includes UNC paths (such as {@code \\server\share\...}) as absolute;
 * callers that must restrict paths to local roots or disallow network shares should enforce that separately.
 */
@Documented
@Constraint(validatedBy = AbsolutePath.Check.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface AbsolutePath {
    /**
     * Error message template when the constraint is violated.
     *
     * @return the default violation message
     */
    String message() default "must be an absolute path";

    /**
     * Bean Validation groups to which this constraint belongs.
     *
     * @return the validation groups
     */
    Class<?>[] groups() default {};

    /**
     * Bean Validation payload associated with this constraint.
     *
     * @return the payload types
     */
    Class<? extends Payload>[] payload() default {};

    /** The check of {@link AbsolutePath}. */
    final class Check implements ConstraintValidator<AbsolutePath, Path> {
        /** Creates a validator instance for {@link AbsolutePath}. */
        public Check() {
        }

        @Override
        public boolean isValid(@Nullable Path value, ConstraintValidatorContext context) {
            return value == null || value.isAbsolute();
        }
    }
}
