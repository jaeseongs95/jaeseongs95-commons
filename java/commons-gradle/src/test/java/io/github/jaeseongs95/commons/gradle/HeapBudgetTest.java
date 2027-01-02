// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A size as the JVM's own options write it, in MiB ({@link HeapBudget}). */
@VeridgerKind("UNIT")
class HeapBudgetTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0939")
    @CsvSource({"0, 0", "0m, 0", "512m, 512", "256M, 256", "' 256m ', 256", "1g, 1024", "2G, 2048", "1024k, 1", "1025K, 2", "1, 1", "1048577, 2", "9223372036854775807, 8796093022208"})
    void aSizeIsReadWithTheJvmsSuffixesAndRoundedUp(String size, long mib) {
        assertEquals(mib, HeapBudget.parseMiB(size));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0940")
    @ValueSource(strings = {"lots", "-512m", "9007199254740992g", "999999999999999999999999m"})
    void aTextThatIsNoSizeOrOverflowsIsRefused(String size) {
        assertThrows(IllegalArgumentException.class, () -> HeapBudget.parseMiB(size));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0941")
    void currentJvmHeapIsPositive() {
        assertTrue(HeapBudget.currentJvmMiB() > 0L);
    }
}
