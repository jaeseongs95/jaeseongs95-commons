// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Names in the order a person reads release names. */
@VeridgerKind("UNIT")
class NaturalOrderTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0132")
    void namesCompareAsReleaseNumbers() {
        List<String> names = new ArrayList<>(List.of("v1.0.10", "1.0.10", "10.0.0", "1.0.9", "v1.0.9", "9.0.0", "1.0",
                "1.01", "1.1", "1.0.9-rc1", "1.0.9-rc10", "1.0.9-rc2", "99999999999999999999", "100000000000000000000", "a",
                "", "1.0.0"));
        names.sort(NaturalOrder.ASCENDING);

        assertEquals(List.of("", "1.0", "1.0.0", "1.0.9", "1.0.9-rc1", "1.0.9-rc2", "1.0.9-rc10", "1.0.10",
                "1.01", "1.1", "9.0.0", "10.0.0", "99999999999999999999", "100000000000000000000", "a", "v1.0.9",
                "v1.0.10"), names);
        for (String left : names) {
            for (String right : names) {
                int forward = NaturalOrder.ASCENDING.compare(left, right);
                assertEquals(-Integer.signum(NaturalOrder.ASCENDING.compare(right, left)), Integer.signum(forward), left + " vs " + right);
                assertEquals(Objects.equals(left, right), forward == 0, left + " equals " + right);
            }
        }
    }

    // TODO-CASE ids with the same part before the number come in the order of the numbers, also past 9999
    @Test
    void idsComeInTheOrderOfTheirNumbers() {
        assertEquals(List.of("ACME-TC-INT-2000", "ACME-TC-INT-9999", "ACME-TC-INT-10000", "ACME-TC-INT-10001", "ACME-TC-UNIT-0001"),
                Stream.of("ACME-TC-UNIT-0001", "ACME-TC-INT-10000", "ACME-TC-INT-9999", "ACME-TC-INT-2000", "ACME-TC-INT-10001")
                        .sorted(NaturalOrder.BY_NUMBER_AFTER_PREFIX).toList());
    }
}
