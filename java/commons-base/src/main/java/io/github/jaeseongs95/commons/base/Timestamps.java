// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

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
public final class Timestamps {
    private static final DateTimeFormatter FORMAT = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();

    private Timestamps() {
    }

    /**
     * Formats an instant as fixed-width UTC ISO-8601 text with milliseconds.
     *
     * @param instant the instant to format
     * @return the formatted UTC timestamp text
     * @throws NullPointerException when {@code instant} is {@code null}
     */
    public static String format(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return FORMAT.format(instant);
    }

    /**
     * Formats a stored UTC {@link LocalDateTime} as fixed-width UTC ISO-8601 text with milliseconds.
     *
     * @param timestamp the UTC timestamp value to format
     * @return the formatted UTC timestamp text
     * @throws NullPointerException when {@code timestamp} is {@code null}
     */
    public static String format(LocalDateTime timestamp) {
        return FORMAT.format(toInstant(timestamp));
    }

    /**
     * Parses an ISO-8601 UTC timestamp text into an {@link Instant}.
     *
     * @param text the ISO-8601 UTC timestamp text
     * @return the parsed instant
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws java.time.format.DateTimeParseException when {@code text} is not a valid ISO-8601 instant
     */
    public static Instant parse(String text) {
        Objects.requireNonNull(text, "text");
        return Instant.parse(text);
    }

    /**
     * Converts an instant into the UTC {@link LocalDateTime} truncated to milliseconds for an ANSI {@code TIMESTAMP} column.
     *
     * @param instant the instant to convert
     * @return the UTC {@link LocalDateTime} truncated to milliseconds
     * @throws NullPointerException when {@code instant} is {@code null}
     */
    public static LocalDateTime toTimestamp(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    /**
     * Parses ISO-8601 UTC text and converts it into a UTC {@link LocalDateTime} truncated to milliseconds.
     *
     * @param text the ISO-8601 UTC timestamp text
     * @return the UTC {@link LocalDateTime} truncated to milliseconds
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws java.time.format.DateTimeParseException when {@code text} is not a valid ISO-8601 instant
     */
    public static LocalDateTime toTimestamp(String text) {
        return toTimestamp(parse(text));
    }

    /**
     * Converts a stored UTC {@link LocalDateTime} back to an {@link Instant}.
     *
     * @param timestamp the UTC timestamp value
     * @return the corresponding {@link Instant}
     * @throws NullPointerException when {@code timestamp} is {@code null}
     */
    public static Instant toInstant(LocalDateTime timestamp) {
        Objects.requireNonNull(timestamp, "timestamp");
        return timestamp.toInstant(ZoneOffset.UTC);
    }

    /**
     * Converts a nullable instant via {@link #toTimestamp(Instant)}.
     *
     * @param instant the instant to convert, or {@code null}
     * @return the UTC {@link LocalDateTime}, or {@code null} when {@code instant} is {@code null}
     */
    public static @Nullable LocalDateTime toTimestampOrNull(@Nullable Instant instant) {
        return instant == null ? null : toTimestamp(instant);
    }

    /**
     * Converts a nullable stored UTC {@link LocalDateTime} via {@link #toInstant(LocalDateTime)}.
     *
     * @param timestamp the UTC timestamp value, or {@code null}
     * @return the corresponding {@link Instant}, or {@code null} when {@code timestamp} is {@code null}
     */
    public static @Nullable Instant toInstantOrNull(@Nullable LocalDateTime timestamp) {
        return timestamp == null ? null : toInstant(timestamp);
    }
}
