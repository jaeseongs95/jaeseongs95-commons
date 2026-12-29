// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;

import org.jspecify.annotations.Nullable;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Every conversion between an instant and what the database stores, in one place. A time column is an ANSI {@code TIMESTAMP} (no time zone) that
 * holds the UTC value of the instant, to the millisecond. The value crosses the JDBC boundary as a {@link LocalDateTime}, never as a
 * {@code java.sql.Timestamp}: a {@code Timestamp} is read and written in the JVM's time zone, so the same instant would be stored as different
 * values by two JVMs (and one that falls in a daylight-saving gap would move). Nothing here reads a zone from the machine.
 *
 * <p>A layer that works with {@code Instant}s only calls this class at the database boundary (in its row converters, for example); the {@code LocalDateTime}
 * methods serve code that reads and writes rows itself.
 *
 * <p>Text is the other form a time takes, on the wire and inside stored JSON: UTC with milliseconds and a fixed width
 * ({@code 2026-01-02T03:04:05.006Z}); the client turns it into its own zone. {@code Instant.toString()} drops zero milliseconds and is not used.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Timestamps {
    private static final DateTimeFormatter FORMAT = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();

    /** The text form of an instant. */
    public static String format(Instant instant) {
        return FORMAT.format(instant);
    }

    /** The text form of a stored value. */
    public static String format(LocalDateTime timestamp) {
        return FORMAT.format(toInstant(timestamp));
    }

    /** The instant of an ISO-8601 UTC text; other text throws {@link java.time.format.DateTimeParseException}. */
    public static Instant parse(String text) {
        return Instant.parse(text);
    }

    /** The value a {@code TIMESTAMP} column holds for this instant: its UTC fields, to the millisecond (the precision every database keeps). */
    public static LocalDateTime toTimestamp(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    /** The value a {@code TIMESTAMP} column holds for a text time. */
    public static LocalDateTime toTimestamp(String text) {
        return toTimestamp(parse(text));
    }

    /** The instant a stored {@code TIMESTAMP} value is. */
    public static Instant toInstant(LocalDateTime timestamp) {
        return timestamp.toInstant(ZoneOffset.UTC);
    }

    /** {@link #toTimestamp(Instant)} for a nullable column. */
    public static @Nullable LocalDateTime toTimestampOrNull(@Nullable Instant instant) {
        return instant == null ? null : toTimestamp(instant);
    }

    /** {@link #toInstant(LocalDateTime)} for a nullable column. */
    public static @Nullable Instant toInstantOrNull(@Nullable LocalDateTime timestamp) {
        return timestamp == null ? null : toInstant(timestamp);
    }
}
