// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A number of any common type as a whole number of a range. */
@VeridgerKind("UNIT")
class WholeNumbersTest {
    private static final long MAX = Integer.MAX_VALUE - 1;

    // TODO-CASE a whole number of every read type is taken and brought into the range
    @Test
    void wholeNumbersAreBroughtIntoTheRange() {
        for (Number fifty : new Number[] {(byte) 50, (short) 50, 50, 50L, BigInteger.valueOf(50), new BigDecimal("50.00"), 50.0, 50.0f, new BigDecimal("5E+1")}) {
            assertEquals(OptionalLong.of(50), WholeNumbers.clamp(fifty, 0, MAX), fifty.toString());
        }
        for (Number below : new Number[] {-1, Long.MIN_VALUE, -5.0f, -1e20, new BigInteger("-18446744073709551566"), new BigDecimal("-1e100000")}) {
            assertEquals(OptionalLong.of(0), WholeNumbers.clamp(below, 0, MAX), below.toString());
        }
        for (Number above : new Number[] {Integer.MAX_VALUE, Long.MAX_VALUE, 1e20, 1e20f, new BigInteger("18446744073709551666"), new BigDecimal("1e100000")}) {
            assertEquals(OptionalLong.of(MAX), WholeNumbers.clamp(above, 0, MAX), above.toString());
        }
        assertEquals(OptionalLong.of(Long.MAX_VALUE), WholeNumbers.clamp(1e300, Long.MIN_VALUE, Long.MAX_VALUE));
    }

    // TODO-CASE a fraction, a number that is not finite and a number of another type are no whole number
    @Test
    void otherNumbersAreNone() {
        for (Number none : new Number[] {50.5, 50.25f, Double.NaN, Float.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                Float.POSITIVE_INFINITY, new BigDecimal("50.000000000000000001"), new BigDecimal("1e-100000"), new AtomicInteger(50)}) {
            assertEquals(OptionalLong.empty(), WholeNumbers.clamp(none, 0, MAX), none.toString());
        }
        assertThrows(IllegalArgumentException.class, () -> WholeNumbers.clamp(1, 2, 1));
    }
}
