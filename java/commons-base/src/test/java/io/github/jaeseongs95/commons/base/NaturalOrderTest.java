// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Names in the order a person reads release names. */
@VeridgerKind("UNIT")
class NaturalOrderTest {
    // TODO-CASE Runs of digits compare by number, beyond a long and with leading zeros, and names equal by number keep a total order by their text.
    @Test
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
}
