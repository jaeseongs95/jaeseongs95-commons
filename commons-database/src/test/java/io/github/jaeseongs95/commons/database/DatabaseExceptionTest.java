// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLTimeoutException;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The reason read from a failure's chain of causes. */
class DatabaseExceptionTest {
    /** Changed requirement: an arbitrary depth limit was removed. The whole chain is read: a reason under many wrappers is still found. */
    @Test
    void aReasonDeepInTheChainIsFound() {
        Throwable failure = new SQLTimeoutException();
        for (int wrapper = 0; wrapper < 40; wrapper++) {
            failure = new RuntimeException(failure);
        }

        assertEquals(Optional.of(DatabaseFailure.STORE_TIMEOUT), DatabaseException.reasonOf(failure));
    }

    @Test
    void aChainThatLeadsBackIntoItselfHasNoReason() {
        RuntimeException first = new RuntimeException();
        RuntimeException second = new RuntimeException(first);
        first.initCause(second);

        assertEquals(Optional.empty(), DatabaseException.reasonOf(second));
    }
}
