// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The numbers of the test cases this test checks. A case says what the product promises and why, and is written before its test; the results of a run are reported by these numbers.
 * One case is checked by one test.
 */
@Documented
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.METHOD)
public @interface VeridgerCase {
    /**
     * The test case identifiers covered by this test method.
     *
     * @return test case identifiers covered by this test method
     */
    String[] value();
}
