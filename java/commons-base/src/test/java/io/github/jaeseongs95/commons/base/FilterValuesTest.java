// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The values of a filter that takes several. */
@VeridgerKind("UNIT")
class FilterValuesTest {
    // TODO-CASE blank and repeated values are left out and the order does not depend on the address
    @Test
    void givenValuesDoNotDependOnTheOrderOfTheAddress() {
        assertEquals(List.of("OPEN", "RESOLVED"), FilterValues.given(Arrays.asList("RESOLVED", " ", null, " OPEN ", "RESOLVED")));
        assertEquals(List.of(), FilterValues.given(null));
        assertEquals(List.of(1, 2), FilterValues.parsed(Arrays.asList("02", "1", "2"), Integer::valueOf).stream().sorted().toList());
    }

    // TODO-CASE typed values are kept once each in their order
    @Test
    void typedValuesAreSorted() {
        assertEquals(List.of(1, 2, 3), FilterValues.sorted(List.of(3, 1, 2, 3)));
        assertEquals(List.of(3, 2, 1), FilterValues.sorted(List.of(3, 1, 2, 3), Comparator.reverseOrder()));
        assertEquals(List.of(), FilterValues.<Integer>sorted(null));
    }
}
