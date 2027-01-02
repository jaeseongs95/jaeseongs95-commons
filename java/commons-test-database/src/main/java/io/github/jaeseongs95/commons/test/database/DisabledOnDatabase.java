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

/** A test or test class with nothing to test on the named products, reported there as disabled with the reason ({@link EnabledOnDatabase}). */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@ExtendWith(DatabaseProductCondition.class)
public @interface DisabledOnDatabase {
    /**
     * The products the test is not about.
     *
     * @return at least one product
     */
    DatabaseProduct[] value();

    /**
     * Why these products have nothing to test.
     *
     * @return the reason
     */
    String reason();
}
