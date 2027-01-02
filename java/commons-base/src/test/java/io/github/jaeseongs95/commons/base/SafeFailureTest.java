// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;

/** What the log is given of a failure: which failures there were and where, and not one word of what they say. */
@VeridgerKind("SEC")
class SafeFailureTest {
    @Test
    @VeridgerCase("CF-TC-SEC-0120")
    void theCopyKeepsTheGraphAndTheStacksAndNeverReadsAMessage() {
        class MessageTrap extends RuntimeException {
            @Serial
            private static final long serialVersionUID = 1L;

            MessageTrap() {
                super("secret-root-token");
            }

            @Override
            public String getMessage() {
                throw new AssertionError("original message must never be read");
            }

            @Override
            public String getLocalizedMessage() {
                throw new AssertionError("original localized message must never be read");
            }

            @Override
            public String toString() {
                throw new AssertionError("original toString must never be read");
            }
        }
        Throwable root = new MessageTrap();
        Throwable cause = new IllegalStateException("secret-cause-token", root);
        Throwable suppressed = new UnsupportedOperationException("secret-suppressed-token");
        root.initCause(cause);
        root.addSuppressed(cause);
        root.addSuppressed(suppressed);
        suppressed.addSuppressed(root);
        SafeFailure safe = SafeFailure.capture(root);
        assertEquals(MessageTrap.class.getName(), safe.getMessage());
        assertArrayEquals(root.getStackTrace(), safe.getStackTrace());
        Throwable safeCause = safe.getCause();
        assertNotNull(safeCause);
        assertArrayEquals(cause.getStackTrace(), safeCause.getStackTrace());
        assertEquals(IllegalStateException.class.getName(), safeCause.getMessage());
        assertSame(safe, safeCause.getCause(), "cause cycle keeps identity");
        assertSame(safeCause, safe.getSuppressed()[0], "shared nodes remain shared");
        assertSame(safe, safe.getSuppressed()[1].getSuppressed()[0]);
        String rendered = ThrowableProxyUtil.asString(new ThrowableProxy(safe));
        assertFalse(rendered.contains("secret-"));
        assertTrue(rendered.contains(IllegalStateException.class.getName()));
        assertTrue(rendered.contains("CIRCULAR REFERENCE"));
    }
}
