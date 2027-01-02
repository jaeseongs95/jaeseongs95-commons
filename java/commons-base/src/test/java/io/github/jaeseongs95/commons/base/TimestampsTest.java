// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The one conversion between an instant and a {@code TIMESTAMP} value. The cases that decide it: the same instant gives the same fields under every
 * JVM zone (Asia/Seoul has no daylight saving, America/New_York has a gap in March and a repeated hour in November, UTC is the reference), and the
 * value reads back as the instant it came from.
 */
@VeridgerKind("UNIT")
class TimestampsTest {
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    /** An instant that is a local time which does not exist in New York (the 2026 gap is 02:00 to 03:00 local, 07:00 to 08:00 UTC) and one in its repeated hour. */
    private static final List<Instant> INSTANTS = List.of(Instant.parse("2026-03-08T07:30:00.123Z"), Instant.parse("2026-11-01T05:30:00.456Z"),
            Instant.parse("2026-11-01T06:30:00.789Z"), Instant.parse("2026-01-02T03:04:05.006Z"), Instant.EPOCH);

    private static <T> T inZone(String zone, java.util.function.Supplier<T> body) {
        TimeZone previous = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        try {
            return body.get();
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0571")
    @ResourceLock(Resources.TIME_ZONE)
    void anInstantIsStoredAsItsUtcFieldsAndReadBackUnderEveryJvmZone() {
        for (Instant instant : INSTANTS) {
            LocalDateTime utc = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
            for (String zone : List.of("UTC", "Asia/Seoul", "America/New_York")) {
                assertEquals(utc, inZone(zone, () -> MILLIS.toTimestamp(instant)), instant + " in " + zone);
                assertEquals(instant, inZone(zone, () -> Timestamps.toInstant(utc)), instant + " in " + zone);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0572")
    void aTimeIsKeptToTheMillisecondAndTheTextIsFixedWidth() {
        Instant fine = Instant.parse("2026-01-02T03:04:05.123456789Z");
        assertEquals(Instant.parse("2026-01-02T03:04:05.123Z"), Timestamps.toInstant(MILLIS.toTimestamp(fine)));
        assertEquals("2026-01-02T03:04:05.000Z", MILLIS.format(Instant.parse("2026-01-02T03:04:05Z")), "zero milliseconds stay: the text sorts as time");
        assertEquals("2026-01-02T03:04:05.123Z", MILLIS.format(MILLIS.toTimestamp(fine)));
        assertEquals(MILLIS.toTimestamp(fine), MILLIS.toTimestamp("2026-01-02T03:04:05.123456789Z"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0573")
    void aNullColumnStaysNull() {
        assertNull(MILLIS.toTimestampOrNull(null));
        assertNull(Timestamps.toInstantOrNull(null));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0143")
    @CsvSource({"SECONDS, 2026-01-02T03:04:05Z", "MILLIS, 2026-01-02T03:04:05.123Z", "MICROS, 2026-01-02T03:04:05.123456Z", "NANOS, 2026-01-02T03:04:05.123456789Z"})
    void eachPrecisionKeepsItsOwnDigits(ChronoUnit precision, String kept) {
        Timestamps timestamps = new Timestamps(precision);
        Instant fine = Instant.parse("2026-01-02T03:04:05.123456789Z");
        Instant cut = Instant.parse(kept);

        assertEquals(kept, timestamps.format(fine));
        assertEquals(cut, timestamps.truncate(fine));
        assertEquals(cut, timestamps.now(Clock.fixed(fine, ZoneOffset.UTC)));
        assertEquals(LocalDateTime.ofInstant(cut, ZoneOffset.UTC), timestamps.toTimestamp(fine));
        assertEquals(kept, timestamps.format(timestamps.toTimestamp(fine)));
        assertEquals(cut, Timestamps.toInstant(timestamps.toTimestamp(kept)));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0144")
    @EnumSource(value = ChronoUnit.class, mode = EnumSource.Mode.EXCLUDE, names = {"SECONDS", "MILLIS", "MICROS", "NANOS"})
    void noOtherUnitIsAPrecision(ChronoUnit unit) {
        assertThrows(IllegalArgumentException.class, () -> new Timestamps(unit));
    }
}
