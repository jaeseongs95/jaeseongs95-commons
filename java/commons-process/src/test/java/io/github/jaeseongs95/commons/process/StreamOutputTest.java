// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class StreamOutputTest {
    @Test
    void emptyAndOmittedFlagReflectCounts() {
        assertEquals("", StreamOutput.EMPTY.head());
        assertEquals("", StreamOutput.EMPTY.tail());
        assertEquals(0, StreamOutput.EMPTY.totalBytes());
        assertEquals(0, StreamOutput.EMPTY.omittedBytes());
        assertFalse(StreamOutput.EMPTY.logTruncated());
        assertFalse(StreamOutput.EMPTY.omitted());

        StreamOutput whole = new StreamOutput("hello", "", 5, 0, false);
        assertFalse(whole.omitted());

        StreamOutput cut = new StreamOutput("he", "lo", 5, 1, true);
        assertTrue(cut.omitted());
        assertTrue(cut.logTruncated());
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void rejectsNullTextAndInconsistentCounts() {
        assertThrows(NullPointerException.class, () -> new StreamOutput(nullValue(), "", 0, 0, false));
        assertThrows(NullPointerException.class, () -> new StreamOutput("", nullValue(), 0, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new StreamOutput("", "", -1, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new StreamOutput("", "", 5, -1, false));
        assertThrows(IllegalArgumentException.class, () -> new StreamOutput("", "", 5, 6, false));
    }
}
