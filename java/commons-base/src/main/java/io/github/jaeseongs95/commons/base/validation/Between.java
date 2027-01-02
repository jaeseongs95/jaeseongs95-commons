// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.OverridesAttribute;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * A whole number from {@link #min} to {@link #max}: {@link Min} and {@link Max} as one constraint, so that the failure names both bounds (the message key
 * {@code commons.validation.out-of-range}). A missing value is valid.
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = {})
@Min(0)
@Max(0)
@ReportAsSingleViolation
public @interface Between {

    /**
     * The message of a number out of the bounds.
     *
     * @return the message key
     */
    String message() default "{commons.validation.out-of-range}";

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
     * The least number.
     *
     * @return the least number
     */
    @OverridesAttribute(constraint = Min.class, name = "value")
    long min();

    /**
     * The greatest number.
     *
     * @return the greatest number
     */
    @OverridesAttribute(constraint = Max.class, name = "value")
    long max();

    /**
     * The path of the failure when it is not the name of the property, such as the name of the form field that the value comes from. The constraint does not read it; what
     * reports the violation does.
     *
     * @return the path, empty for the name of the property
     */
    String path() default "";
}
