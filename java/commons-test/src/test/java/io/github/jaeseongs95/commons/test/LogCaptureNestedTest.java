// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.veridger.adapter.junit5.VeridgerKind;

/** The capture that a class asks for holds for the tests of its nested classes too. */
@VeridgerKind("UNIT")
@LogCapture.Of(value = LogCaptureNestedTest.Logged.class, level = Level.WARN)
class LogCaptureNestedTest {
    /** Its logger is this test's alone. */
    static final class Logged {
    }

    @Nested
    class Inner {
        // TODO-CASE A test of a nested class gets the capture that the class around it asks for.
        @Test
        void theCaptureOfTheOuterClassIsGiven(LogCapture capture) {
            LoggerFactory.getLogger(Logged.class).warn("inside");

            assertEquals(List.of("inside"), capture.messages());
        }
    }
}
