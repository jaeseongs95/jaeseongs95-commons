// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A size as the JVM's own options write it, in MiB ({@link HeapBudget}). */
class HeapBudgetTest {
    @ParameterizedTest
    @CsvSource({"512m, 512", "256M, 256", "' 256m ', 256", "1g, 1024", "2G, 2048", "1024k, 1", "1025K, 2", "1, 1", "1048577, 2"})
    void aSizeIsReadWithTheJvmsSuffixesAndRoundedUp(String size, long mib) {
        assertEquals(mib, HeapBudget.parseMiB(size));
    }

    @Test
    void aTextThatIsNoSizeIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> HeapBudget.parseMiB("lots"));
    }
}
