// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import org.jspecify.annotations.Nullable;

/** The values of an object agree with each other: {@link SelfConsistent#inconsistencies()} is empty. */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Consistent.Check.class)
public @interface Consistent {

    /**
     * The message of the one violation. An application that reports each inconsistency asks the object for them.
     *
     * @return the message key
     */
    String message() default "{commons.validation.inconsistent}";

    /**
     * The groups of the constraint.
     *
     * @return the groups
     */
    Class<?>[] groups() default {};

    /**
     * The payload of the constraint.
     *
     * @return the payload types
     */
    Class<? extends Payload>[] payload() default {};

    /** Asks the object. */
    final class Check implements ConstraintValidator<Consistent, SelfConsistent<?>> {
        /** Creates the validator, which a validation provider does. */
        public Check() {
        }

        @Override
        public boolean isValid(@Nullable SelfConsistent<?> value, ConstraintValidatorContext context) {
            return value == null || value.inconsistencies().isEmpty();
        }
    }
}
