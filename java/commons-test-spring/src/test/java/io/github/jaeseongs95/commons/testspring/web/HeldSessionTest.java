// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** A held session shows whether a second request waits for the one that reads a one-time attribute. */
@Timeout(120)
@VeridgerKind("UNIT")
class HeldSessionTest {
    private static final Duration LONG = Duration.ofSeconds(30);

    private static Callable<Boolean> take(HeldSession session) {
        return () -> {
            Object value = session.getAttribute("once");
            session.removeAttribute("once");
            return value != null;
        };
    }

    // TODO-CASE A request that takes an attribute under the lock of the session makes the second one wait, and only the first gets it.
    @Test
    void aLockedTakeIsGivenOnce() throws Exception {
        HeldSession session = new HeldSession("once", LONG);
        session.setAttribute("once", "value");
        Callable<Boolean> locked = () -> {
            synchronized (session) {
                return take(session).call();
            }
        };

        assertEquals(List.of(true, false), session.inTurn(locked, locked));
    }

    // TODO-CASE A request that takes an attribute without the lock of the session is reported, since the second one does not wait.
    @Test
    void anUnlockedTakeFails() {
        HeldSession session = new HeldSession("once", LONG);
        session.setAttribute("once", "value");

        assertThrows(AssertionError.class, () -> session.inTurn(take(session), take(session)));
    }

    // TODO-CASE A first request that never reads the attribute fails the check instead of passing it.
    @Test
    void aFirstRequestThatDoesNotReadFails() {
        HeldSession session = new HeldSession("once", LONG);

        assertThrows(AssertionError.class, () -> session.inTurn(() -> false, take(session)));
    }
}
