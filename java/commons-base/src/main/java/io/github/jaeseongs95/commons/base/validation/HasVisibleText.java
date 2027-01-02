// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.github.jaeseongs95.commons.base.VisibleText;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import org.jspecify.annotations.Nullable;

/**
 * A text of which a reader sees something, by the rules of {@link VisibleText}: no character that a field of its lines may not hold (the message key
 * {@code commons.validation.control-character}), not missing, and more than white space, blank fillers and combining marks ({@code commons.validation.required}). The value is
 * judged as it is and never cleaned.
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = HasVisibleText.Check.class)
public @interface HasVisibleText {

    /**
     * The message of a missing or blank text.
     *
     * @return the message key
     */
    String message() default "{commons.validation.required}";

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

    /**
     * Whether the field holds many lines: only then may the text hold line feeds and tabs.
     *
     * @return {@code true} for a field of many lines
     */
    boolean multiLine() default false;

    /**
     * Whether the field may be left out: then a missing text is right too, but never one that shows nothing.
     *
     * @return {@code true} if the text may be missing
     */
    boolean optional() default false;

    /** Asks {@link VisibleText}. */
    final class Check implements ConstraintValidator<HasVisibleText, String> {
        private boolean multiLine;
        private boolean optional;

        /** Creates the validator, which a validation provider does. */
        public Check() {
        }

        @Override
        public void initialize(HasVisibleText constraint) {
            multiLine = constraint.multiLine();
            optional = constraint.optional();
        }

        @Override
        public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
            if (value == null) {
                return optional;
            }
            if (VisibleText.firstDisallowed(value, multiLine) >= 0) {
                context.disableDefaultConstraintViolation();
                context.buildConstraintViolationWithTemplate("{commons.validation.control-character}").addConstraintViolation();
                return false;
            }
            return VisibleText.hasVisibleGlyph(value);
        }
    }
}
