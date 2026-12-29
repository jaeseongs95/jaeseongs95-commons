// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * The input rule of a secret that travels in a request as a {@link io.github.jaeseongs95.commons.base.SecretValue}: at least one character and no control character
 * (the rule {@code @NotEmpty} and {@code @Pattern("^[^\p{Cc}]*$")} state for a text; those constraints do not apply to a secret value, which is not
 * a {@code CharSequence}). Its length is bounded by the request body limit only. A violation names the field, never its value. An absent value is valid, as it is for {@code @Size}.
 */
@Documented
@Constraint(validatedBy = SecretTextValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface SecretText {
    /**
     * Error message template when the constraint is violated.
     *
     * @return the default violation message
     */
    String message() default "The secret is not accepted";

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
}
