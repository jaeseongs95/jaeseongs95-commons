// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.extension.ExtendWith;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * A test or test class that is about the named products alone: on another one it is reported as disabled, with the reason. A test never returns early for the product it is on,
 * which would report a pass for nothing. The product is the one of the settings' URL; without settings the test fails.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@ExtendWith(DatabaseProductCondition.class)
public @interface EnabledOnDatabase {
    /**
     * The products the test is about.
     *
     * @return at least one product
     */
    DatabaseProduct[] value();

    /**
     * Why the other products have nothing to test.
     *
     * @return the reason
     */
    String reason();
}
