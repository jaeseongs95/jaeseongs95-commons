// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Work that takes rows away batch by batch. */
@VeridgerKind("UNIT")
class BatchesTest {
    // TODO-CASE a run ends at the first batch that is not full, and reports the limit only when its last batch was full
    @Test
    void aRunEndsAtAShortBatchOrAtTheLimit() {
        List<Integer> asked = new ArrayList<>();
        int[] left = {7};
        assertEquals(new Batches.Run(3, false), Batches.drain(3, 10, size -> {
            asked.add(size);
            int taken = Math.min(size, left[0]);
            left[0] -= taken;
            return taken;
        }));
        assertEquals(List.of(3, 3, 3), asked);
        assertEquals(new Batches.Run(2, true), Batches.drain(3, 2, size -> size));
        assertEquals(new Batches.Run(1, false), Batches.drain(3, 2, size -> 0));
    }

    // TODO-CASE a failing batch ends the run with its own failure, and bounds below one or a negative count are refused
    @Test
    void aFailureEndsTheRun() {
        IllegalStateException failure = new IllegalStateException("gone");
        int[] calls = {0};
        assertSame(failure, assertThrows(IllegalStateException.class, () -> Batches.drain(2, 5, size -> {
            if (++calls[0] == 2) {
                throw failure;
            }
            return size;
        })));
        assertEquals(2, calls[0]);
        assertThrows(IllegalArgumentException.class, () -> Batches.drain(0, 1, size -> 0));
        assertThrows(IllegalArgumentException.class, () -> Batches.drain(1, 0, size -> 0));
        assertThrows(IllegalStateException.class, () -> Batches.drain(1, 1, size -> -1));
    }
}
