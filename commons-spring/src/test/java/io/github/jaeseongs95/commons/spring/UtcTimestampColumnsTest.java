// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * The one conversion between an {@code Instant} and a {@code TIMESTAMP} column ({@link UtcTimestampColumns}): writing gives the UTC fields of the moment to the millisecond; reading
 * the driver's value of a column (a Timestamp of the stored fields, built in the JVM's zone) gives the instant those fields are in UTC, in any zone; and with UTC as the JVM's zone
 * no stored time falls in the hour another zone skips.
 */
@VeridgerKind("UNIT")
class UtcTimestampColumnsTest {
    private final UtcTimestampColumns.ToColumn writing = new UtcTimestampColumns.ToColumn();
    private final UtcTimestampColumns.FromColumn reading = new UtcTimestampColumns.FromColumn();

    @Test
    void anInstantIsItsUtcFieldsToTheMillisecond() {
        assertEquals(LocalDateTime.parse("2026-12-31T23:59:59.999"), writing.convert(Instant.parse("2026-12-31T23:59:59.999Z")));
        assertEquals(LocalDateTime.parse("2026-01-02T03:04:05.123"), writing.convert(Instant.parse("2026-01-02T03:04:05.123456789Z")), "to the millisecond");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Asia/Seoul", "America/New_York", "UTC"})
    void whatTheDriverReadsIsTheInstantOfTheStoredFieldsInAnyZone(String zone) {
        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            assertEquals(Instant.parse("2026-01-02T03:04:05.006Z"), reading.convert(Timestamp.valueOf(LocalDateTime.parse("2026-01-02T03:04:05.006"))));
        } finally {
            TimeZone.setDefault(before);
        }
    }

    /** The zone of the JVM that stored a time is not the zone of the JVM that reads it: the moment is the same. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0005")
    void aTimeStoredInOneZoneIsReadAsTheSameMomentInAnother() {
        // A moment that is a local time of neither zone's gap, so the driver's Timestamp of the stored fields is not moved.
        Instant moment = Instant.parse("2026-01-02T03:04:05.006Z");
        TimeZone before = TimeZone.getDefault();
        try {
            for (String writerZone : new String[] {"Asia/Seoul", "America/New_York", "UTC"}) {
                TimeZone.setDefault(TimeZone.getTimeZone(writerZone));
                LocalDateTime stored = writing.convert(moment);
                for (String readerZone : new String[] {"Asia/Seoul", "America/New_York", "UTC"}) {
                    TimeZone.setDefault(TimeZone.getTimeZone(readerZone));
                    assertEquals(moment, reading.convert(Timestamp.valueOf(stored)), writerZone + " to " + readerZone);
                }
            }
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @Test
    void utcAsTheJvmZoneMakesTheDriverReadATimestampOfTheStoredFieldsSoNoWallTimeFallsInAnotherZonesGap() {
        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            // the wall time of 02:30 on the night the clocks of New York skip from 02:00 to 03:00: stored as UTC fields, it is a valid time
            LocalDateTime stored = LocalDateTime.parse("2026-03-08T02:30:00.123");
            // the driver builds the Timestamp of a column from its fields in the JVM's zone, as Timestamp.valueOf does
            assertNotEquals(stored, Timestamp.valueOf(stored).toLocalDateTime(), "precondition: in this zone the time does not exist and the Timestamp is moved");

            UtcTimestampColumns.useUtcAsTheJvmZone();

            assertEquals(stored, Timestamp.valueOf(stored).toLocalDateTime(), "the Timestamp of the fields is built in UTC, which has no gap");
            assertEquals(Instant.parse("2026-03-08T02:30:00.123Z"), reading.convert(Timestamp.valueOf(stored)), "the instant of the stored fields, not moved by an hour");
        } finally {
            TimeZone.setDefault(before);
        }
    }
}
