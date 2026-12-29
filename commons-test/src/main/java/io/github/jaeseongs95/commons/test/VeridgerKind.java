// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The kind of the test cases a class checks: UNIT, INT, E2E, SEC, UI, CLI, MIG or MANUAL. It is the kind in the number of every {@link VeridgerCase} of the class. */
@Documented
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.TYPE)
public @interface VeridgerKind {
    /**
     * The test case kind code for this class.
     *
     * @return test case kind code
     */
    String value();
}
