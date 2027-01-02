// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The name under which an application refuses the value of a field of a request body, for a field whose own name is another one, such as {@code project_id} for the
 * {@code id} of a new project. A field whose two names differ only in spelling ({@code name_ko} and {@code nameKo}) needs none ({@link RequestFieldNames}).
 */
@Documented
@Target(ElementType.RECORD_COMPONENT)
@Retention(RetentionPolicy.RUNTIME)
public @interface WireName {

    /**
     * The name a refusal gives the field.
     *
     * @return the name
     */
    String value();
}
