// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The value of this argument is one of the constants of closed sets. The schema carries them as its enumeration and a value outside them is refused before the tool
 * runs, unless {@link #readByTheTool()} says otherwise. A constant that is a {@link io.github.jaeseongs95.commons.base.Token} is named by its token, otherwise by
 * its constant name.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.PARAMETER, ElementType.RECORD_COMPONENT, ElementType.FIELD})
public @interface Choice {

    /**
     * The enums whose constants make the set, in order.
     *
     * @return the enums
     */
    Class<? extends Enum<?>>[] from();

    /**
     * Fixed literal values before the constants, for instance filter shorthands such as {@code all}.
     *
     * @return the literals
     */
    String[] fixed() default {};

    /**
     * When not empty, only the constants of {@link #from()} with these names.
     *
     * @return the names
     */
    String[] only() default {};

    /**
     * The names of the constants of {@link #from()} that are left out.
     *
     * @return the names
     */
    String[] exclude() default {};

    /**
     * Whether the tool itself reads the value, takes other spellings of it too, such as another case, and refuses what it does not know. The schema then names the
     * values as {@code examples} and not as an enumeration, which would call those spellings invalid, and the description of the argument says which ones the tool
     * takes.
     *
     * @return whether it does
     */
    boolean readByTheTool() default false;
}
