// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A span is written in the largest unit that divides it exactly. */
@VeridgerKind("UNIT")
class DurationTextTest {
    // TODO-CASE a span is written in days, hours, minutes or seconds, whole seconds only
    @Test
    void theLargestExactUnit() {
        assertEquals("2d", DurationText.format(Duration.ofDays(2)));
        assertEquals("6h", DurationText.format(Duration.ofHours(6)));
        assertEquals("15m", DurationText.format(Duration.ofMinutes(15)));
        assertEquals("90s", DurationText.format(Duration.ofSeconds(90)));
        assertEquals("25h", DurationText.format(Duration.ofHours(25)));
        assertEquals("0s", DurationText.format(Duration.ZERO));
        assertEquals("1m", DurationText.format(Duration.ofMillis(60_999)));
        assertEquals("-60s", DurationText.format(Duration.ofSeconds(-60)));
    }
}
