// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import io.github.jaeseongs95.commons.base.Token;

/**
 * The outcome of one test case in one run: the first attempt passed or a retry passed ({@link #PASS}, see the flaky flag of a result), it failed an assertion
 * ({@link #FAIL}), it broke before it could decide ({@link #ERROR}), or it did not run here ({@link #SKIP}).
 */
public enum TestOutcome implements Token {
    /** The test passed, at once or on a retry. */
    PASS,
    /** An assertion of the test failed. */
    FAIL,
    /** The test broke before it could decide. */
    ERROR,
    /** The test did not run. */
    SKIP;

    @Override
    public String token() {
        return name();
    }
}
