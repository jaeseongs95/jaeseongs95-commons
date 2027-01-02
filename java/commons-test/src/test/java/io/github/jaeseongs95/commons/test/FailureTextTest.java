// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text of a failure holds what every cause said, in full. */
@VeridgerKind("UNIT")
class FailureTextTest {
    // TODO-CASE The text of a failure holds the whole message of every cause and the further lines of each.
    @Test
    void everyCauseIsToldInFull() {
        String longMessage = "x".repeat(100_000);
        Throwable failure = new IllegalStateException("outer", new IOException(longMessage));

        assertEquals("outer\n" + longMessage + "\n", FailureText.of(failure));
        assertEquals("outer\nIllegalStateException\n" + longMessage + "\nIOException\n",
                FailureText.of(failure, cause -> Stream.of(cause.getClass().getSimpleName())));
        assertEquals("", FailureText.of(null));
    }

    // TODO-CASE A chain of causes that returns to itself is told once.
    @Test
    void aCircleOfCausesEnds() {
        Exception first = new Exception("first");
        Exception second = new Exception("second", first);
        first.initCause(second);

        assertEquals("first\nsecond\n", FailureText.of(first));
    }
}
