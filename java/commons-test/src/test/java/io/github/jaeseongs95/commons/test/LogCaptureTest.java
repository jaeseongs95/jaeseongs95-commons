// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A capture holds what is written from its level on and leaves the logger as it found it. */
@VeridgerKind("UNIT")
@Isolated("changes the level of a logger the whole JVM shares")
class LogCaptureTest {
    /** Its logger is this test's alone. */
    private static final class Logged {
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0251")
    void aCaptureKeepsFromItsLevelAndRestoresTheLogger() {
        var log = LoggerFactory.getLogger(Logged.class);
        ch.qos.logback.classic.Logger logback = (ch.qos.logback.classic.Logger) log;

        try (LogCapture capture = LogCapture.of(Level.WARN, Logged.class)) {
            log.info("below");
            log.warn("at {}", "level");
            assertEquals(List.of("at level"), capture.messages());
            capture.clear();
            assertEquals(List.of(), capture.messages());
        }

        assertNull(logback.getLevel());
    }

    private static final class Twice {
    }

    // TODO-CASE A class named twice gets back the level it had before the capture.
    @Test
    void aLoggerNamedTwiceGetsItsFirstLevelBack() {
        ch.qos.logback.classic.Logger logback = LogCapture.logger(Twice.class.getName());

        try (LogCapture capture = LogCapture.of(Level.WARN, Twice.class, Twice.class)) {
            LoggerFactory.getLogger(Twice.class).warn("once");
            assertEquals(List.of("once"), capture.messages());
        }

        assertNull(logback.getLevel());
    }

    // TODO-CASE Each named logger is captured from its own level at the root, and all get their levels back and the capture is taken off.
    @Test
    void namedLoggersAreCapturedAtTheRootFromTheirOwnLevels() {
        String fine = "capture-test.fine";
        String coarse = "capture-test.coarse";
        var first = LoggerFactory.getLogger(fine + ".child");
        var second = LoggerFactory.getLogger(coarse);
        LogCapture capture = LogCapture.ofLoggers(Map.of(fine, Level.DEBUG, coarse, Level.ERROR));

        try (capture) {
            first.debug("fine debug");
            second.warn("coarse warning");
            second.error("coarse error");
        }
        first.error("after");

        assertEquals(List.of("fine debug", "coarse error"), capture.messages().stream().filter(message -> message.startsWith("fine") || message.startsWith("coarse")
                || "after".equals(message)).toList());
        assertNull(LogCapture.logger(fine).getLevel());
        assertNull(LogCapture.logger(coarse).getLevel());
    }
}
