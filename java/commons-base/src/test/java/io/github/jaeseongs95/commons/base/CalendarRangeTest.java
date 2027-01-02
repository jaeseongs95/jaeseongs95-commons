// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The instants of a range of calendar days in a zone. */
@VeridgerKind("UNIT")
class CalendarRangeTest {
    // TODO-CASE a range runs from the start of the first day to the start of the day after the last one, in the zone
    @Test
    void bothDaysAreIncluded() {
        LocalDate day = LocalDate.of(2027, 1, 2);
        assertEquals(new CalendarRange.Range(Instant.parse("2027-01-01T15:00:00Z"), Instant.parse("2027-01-02T15:00:00Z")),
                CalendarRange.of(day, day, ZoneId.of("Asia/Seoul")));
        assertEquals(new CalendarRange.Range(null, Instant.parse("2027-01-03T00:00:00Z")), CalendarRange.of(null, day, ZoneOffset.UTC));
        assertEquals(new CalendarRange.Range(Instant.parse("2027-01-02T00:00:00Z"), null), CalendarRange.of(day, null, ZoneOffset.UTC));
        assertEquals(new CalendarRange.Range(null, null), CalendarRange.of(null, null, ZoneOffset.UTC));
        assertEquals(Instant.parse("+10000-01-01T00:00:00Z"), CalendarRange.of(null, CalendarRange.LAST_DAY, ZoneOffset.UTC).until());
    }

    // TODO-CASE a day outside the years 1 to 9999 or a last day before the first one is refused, naming the day and what it can be
    @Test
    void aDayThatARangeCannotHaveIsNamed() {
        LocalDate day = LocalDate.of(2027, 1, 2);
        refused(CalendarRange.Bound.FROM, CalendarRange.FIRST_DAY, LocalDate.of(0, 12, 31), null);
        refused(CalendarRange.Bound.FROM, CalendarRange.FIRST_DAY, LocalDate.of(10000, 1, 1), null);
        refused(CalendarRange.Bound.TO, CalendarRange.FIRST_DAY, null, LocalDate.of(10000, 1, 1));
        refused(CalendarRange.Bound.TO, day, day, day.minusDays(1));
    }

    private static void refused(CalendarRange.Bound bound, LocalDate first, LocalDate from, LocalDate to) {
        CalendarRange.OutOfRangeException refused =
                assertThrows(CalendarRange.OutOfRangeException.class, () -> CalendarRange.of(from, to, ZoneOffset.UTC));
        assertEquals(bound, refused.bound());
        assertEquals(first, refused.first());
    }
}
