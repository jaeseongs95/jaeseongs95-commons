// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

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

/** The most bytes a text may take as UTF-8 ({@code @Size} counts characters); null is not this constraint's to refuse. */
@Documented
@Constraint(validatedBy = Utf8Size.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface Utf8Size {
    /**
     * Maximum permitted UTF-8 byte length.
     *
     * @return maximum UTF-8 bytes
     */
    int max();

    /**
     * Validation error message template.
     *
     * @return message template
     */
    String message() default "must take at most {max} bytes as UTF-8";

    /**
     * Validation groups.
     *
     * @return validation groups
     */
    Class<?>[] groups() default {};

    /**
     * Custom payload types.
     *
     * @return payload types
     */
    Class<? extends Payload>[] payload() default {};

    /** Validator enforcing {@link Utf8Size} without allocating a UTF-8 byte array. */
    final class Validator implements ConstraintValidator<Utf8Size, String> {
        private int max;

        /** Creates a UTF-8 byte-length validator. */
        public Validator() {
        }

        @Override
        public void initialize(Utf8Size limit) {
            max = limit.max();
        }

        @Override
        public boolean isValid(@Nullable String text, ConstraintValidatorContext context) {
            if (text == null) {
                return true;
            }
            if (max < 0) {
                return false;
            }
            long bytes = 0;
            int length = text.length();
            for (int i = 0; i < length; i++) {
                char c = text.charAt(i);
                if (c < 0x80) {
                    bytes += 1;
                } else if (c < 0x800) {
                    bytes += 2;
                } else if (Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(text.charAt(i + 1))) {
                    bytes += 4;
                    i++;
                } else if (Character.isSurrogate(c)) {
                    bytes += 1;
                } else {
                    bytes += 3;
                }
                if (bytes > max) {
                    return false;
                }
            }
            return true;
        }
    }
}
