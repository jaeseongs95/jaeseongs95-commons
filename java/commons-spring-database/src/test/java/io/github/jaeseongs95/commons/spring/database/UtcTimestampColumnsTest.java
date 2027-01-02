// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.convert.converter.Converter;

import io.github.jaeseongs95.commons.base.Timestamps;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The one conversion between an {@code Instant} and a {@code TIMESTAMP} column ({@link UtcTimestampColumns}): writing gives the UTC fields of the moment to the precision the caller
 * states; reading the driver's value of a column (a Timestamp of the stored fields, built in the JVM's zone, or their LocalDateTime) gives the instant those fields are in UTC, in
 * any zone; and with UTC as the JVM's zone no stored time falls in the hour another zone skips.
 */
@VeridgerKind("UNIT")
class UtcTimestampColumnsTest {
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);
    private static final Timestamps MICROS = new Timestamps(ChronoUnit.MICROS);

    private final UtcTimestampColumns.ToColumn writing = new UtcTimestampColumns.ToColumn(MILLIS);
    private final UtcTimestampColumns.FromTimestamp reading = new UtcTimestampColumns.FromTimestamp();

    @Test
    void anInstantIsItsUtcFieldsToTheMillisecond() {
        assertEquals(LocalDateTime.parse("2026-12-31T23:59:59.999"), writing.convert(Instant.parse("2026-12-31T23:59:59.999Z")));
        assertEquals(LocalDateTime.parse("2026-01-02T03:04:05.123"), writing.convert(Instant.parse("2026-01-02T03:04:05.123456789Z")), "to the millisecond");
    }

    // TODO-CASE an instant is written to the microsecond where the columns hold microseconds and reads back equal
    @Test
    void anInstantKeepsItsMicrosecondsWhereTheColumnsHoldThem() {
        Instant moment = Instant.parse("2026-11-05T10:00:00.123456789Z");
        LocalDateTime stored = new UtcTimestampColumns.ToColumn(MICROS).convert(moment);
        assertEquals(LocalDateTime.parse("2026-11-05T10:00:00.123456"), stored);
        assertEquals(Instant.parse("2026-11-05T10:00:00.123456Z"), new UtcTimestampColumns.FromLocalDateTime().convert(stored));
    }

    // TODO-CASE a LocalDateTime the driver hands over is read as UTC whatever the zone of the JVM is
    @ParameterizedTest
    @ResourceLock(Resources.TIME_ZONE)
    @ValueSource(strings = {"Asia/Seoul", "America/New_York", "UTC"})
    void aLocalDateTimeOfTheDriverIsReadAsUtcInAnyZone(String zone) {
        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            assertEquals(Instant.parse("2026-03-08T02:30:00.123456Z"),
                    new UtcTimestampColumns.FromLocalDateTime().convert(LocalDateTime.parse("2026-03-08T02:30:00.123456")));
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @ParameterizedTest
    @ResourceLock(Resources.TIME_ZONE)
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
    @ResourceLock(Resources.TIME_ZONE)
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
    @ResourceLock(Resources.TIME_ZONE)
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void utcAsTheJvmZoneMakesTheDriverReadATimestampOfTheStoredFieldsSoNoWallTimeFallsInAnotherZonesGap() {
        TimeZone before = TimeZone.getDefault();
        String propertyBefore = System.getProperty("user.timezone");
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            System.setProperty("user.timezone", "America/New_York");
            // the wall time of 02:30 on the night the clocks of New York skip from 02:00 to 03:00: stored as UTC fields, it is a valid time
            LocalDateTime stored = LocalDateTime.parse("2026-03-08T02:30:00.123");
            // the driver builds the Timestamp of a column from its fields in the JVM's zone, as Timestamp.valueOf does
            assertNotEquals(stored, Timestamp.valueOf(stored).toLocalDateTime(), "precondition: in this zone the time does not exist and the Timestamp is moved");

            UtcTimestampColumns.useUtcAsTheJvmZone();

            assertEquals("UTC", System.getProperty("user.timezone"));
            assertEquals(stored, Timestamp.valueOf(stored).toLocalDateTime(), "the Timestamp of the fields is built in UTC, which has no gap");
            assertEquals(Instant.parse("2026-03-08T02:30:00.123Z"), reading.convert(Timestamp.valueOf(stored)), "the instant of the stored fields, not moved by an hour");
        } finally {
            TimeZone.setDefault(before);
            if (propertyBefore == null) {
                System.clearProperty("user.timezone");
            } else {
                System.setProperty("user.timezone", propertyBefore);
            }
        }
    }

    @Test
    void helperMethodsConvertInstantsAndResultSetTimestampsIncludingNull() throws SQLException {
        List<Converter<?, ?>> converters = UtcTimestampColumns.converters(MILLIS);
        assertEquals(3, converters.size());

        Instant moment = Instant.parse("2026-05-06T07:08:09.123456Z");
        LocalDateTime expected = LocalDateTime.parse("2026-05-06T07:08:09.123");
        assertEquals(expected, UtcTimestampColumns.toColumn(MILLIS).convert(moment));

        UtcTimestampColumns columns = new UtcTimestampColumns(MILLIS);
        assertEquals(expected, columns.column(moment));
        assertEquals(Instant.parse("2026-05-06T07:08:09.123Z"), columns.instant(resultSetReturning(expected), "created_at"));
        assertNull(columns.instant(resultSetReturning(null), "created_at"));
        assertEquals(Instant.parse("2026-05-06T07:08:09.123Z"), columns.presentInstant(resultSetReturning(expected), "created_at"));
        NullPointerException missing = assertThrows(NullPointerException.class, () -> columns.presentInstant(resultSetReturning(null), "created_at"));
        assertEquals("created_at", missing.getMessage());
    }

    private static ResultSet resultSetReturning(@Nullable LocalDateTime value) {
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[] {ResultSet.class}, (_, method, args) -> {
            if ("getObject".equals(method.getName()) && args != null && args.length == 2 && "created_at".equals(args[0]) && LocalDateTime.class.equals(args[1])) {
                return value;
            }
            throw new UnsupportedOperationException(method.getName());
        });
    }
}
