// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Steps run at the same time, every one to its end, and no failure of one is lost. */
@VeridgerKind("UNIT")
class SideBySideTest {

    /** A step that ends only once the other step has begun too. */
    private static SideBySide.Step meeting(CountDownLatch both, SideBySide.Step after) {
        return () -> {
            both.countDown();
            if (!both.await(1, TimeUnit.MINUTES)) {
                throw new IllegalStateException("the other step did not run meanwhile");
            }
            after.run();
        };
    }

    // TODO-CASE Each step begins while the other still runs, and the failure of one is thrown after both have run.
    @Test
    void theStepsRunSideBySide() {
        CountDownLatch both = new CountDownLatch(2);
        IOException failure = new IOException("first stop");

        IOException thrown = assertThrows(IOException.class, () -> SideBySide.run(List.of(meeting(both, () -> {
            throw failure;
        }), meeting(both, () -> {
        }))));
        assertSame(failure, thrown);
        assertEquals(0, both.getCount());
    }

    // TODO-CASE The failure of the first step of the list is thrown with the others suppressed in it.
    @Test
    void theOtherFailuresAreSuppressedInTheFirst() {
        IOException first = new IOException("first");
        IllegalStateException second = new IllegalStateException("second");

        IOException thrown = assertThrows(IOException.class, () -> SideBySide.run(List.of(() -> {
            throw first;
        }, () -> {
            throw second;
        })));
        assertSame(first, thrown);
        assertArrayEquals(new Throwable[] {second}, thrown.getSuppressed());
    }

    // TODO-CASE Two steps that throw one and the same exception give that exception, not a refusal to suppress itself.
    @Test
    void oneExceptionOfTwoStepsIsThrownAsItIs() {
        IOException shared = new IOException("shared");
        SideBySide.Step failing = () -> {
            throw shared;
        };

        assertSame(shared, assertThrows(IOException.class, () -> SideBySide.run(List.of(failing, failing))));
        assertEquals(0, shared.getSuppressed().length);
    }

    // TODO-CASE No step to run side by side is no failure.
    @Test
    void noStepIsNoFailure() {
        assertDoesNotThrow(() -> SideBySide.run(List.of()));
    }
}
