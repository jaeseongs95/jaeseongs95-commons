// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.veridger.adapter.junit5.VeridgerKind;

/** A capture holds what is written from its level on and leaves the logger as it found it. */
@VeridgerKind("UNIT")
@Isolated("changes the level of a logger the whole JVM shares")
class LogCaptureTest {
    /** Its logger is this test's alone. */
    private static final class Logged {
    }

    // TODO-CASE A capture keeps lines from its level on and gives the logger its level back when closed.
    @Test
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
}
