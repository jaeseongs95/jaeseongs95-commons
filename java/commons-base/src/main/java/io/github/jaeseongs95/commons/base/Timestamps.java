// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Every conversion between an instant and what the database stores, at one precision that the caller chooses. There is no default: what is cut off an instant is a decision
 * about stored data, so it is written where it is made. A time column is an ANSI {@code TIMESTAMP} (no time zone) that holds the UTC value of the instant. The value crosses
 * the JDBC boundary as a {@link LocalDateTime}, never as a {@code java.sql.Timestamp}: a {@code Timestamp} is read and written in the JVM's time zone, so the same instant
 * would be stored as different values by two JVMs (and one that falls in a daylight-saving gap would move). Nothing here reads a zone from the machine.
 *
 * <p>A layer that works with {@code Instant}s only calls this class at the database boundary (in its row converters, for example); the {@code LocalDateTime}
 * methods serve code that reads and writes rows itself.
 *
 * <p>Text is the other form a time takes, on the wire and inside stored JSON: UTC with a fixed width of as many fraction digits as the precision has
 * ({@code 2026-01-02T03:04:05.006Z} to the millisecond); the client turns it into its own zone. {@code Instant.toString()} drops zero digits and is not used.
 * An instant is cut off at the precision, never rounded up.
 *
 * @param precision how much of an instant is kept: {@link ChronoUnit#SECONDS}, {@link ChronoUnit#MILLIS}, {@link ChronoUnit#MICROS} or {@link ChronoUnit#NANOS}
 */
public record Timestamps(ChronoUnit precision) {
    private static final DateTimeFormatter SECONDS = fixedWidth(0);
    private static final DateTimeFormatter MILLIS = fixedWidth(3);
    private static final DateTimeFormatter MICROS = fixedWidth(6);
    private static final DateTimeFormatter NANOS = fixedWidth(9);

    /**
     * Accepts the four precisions a timestamp text has a fixed width for.
     *
     * @throws NullPointerException when {@code precision} is {@code null}
     * @throws IllegalArgumentException when {@code precision} is another unit
     */
    public Timestamps {
        Objects.requireNonNull(precision, "precision");
        if (precision != ChronoUnit.SECONDS && precision != ChronoUnit.MILLIS && precision != ChronoUnit.MICROS && precision != ChronoUnit.NANOS) {
            throw new IllegalArgumentException("A timestamp is kept to seconds, milliseconds, microseconds or nanoseconds, not to " + precision);
        }
    }

    private static DateTimeFormatter fixedWidth(int fractionDigits) {
        return new DateTimeFormatterBuilder().appendInstant(fractionDigits).toFormatter();
    }

    private DateTimeFormatter formatter() {
        return switch (precision) {
            case SECONDS -> SECONDS;
            case MILLIS -> MILLIS;
            case MICROS -> MICROS;
            default -> NANOS;
        };
    }

    /**
     * Formats an instant as fixed-width UTC ISO-8601 text.
     *
     * @param instant the instant to format
     * @return the formatted UTC timestamp text
     * @throws NullPointerException when {@code instant} is {@code null}
     */
    public String format(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return formatter().format(instant);
    }

    /**
     * Formats a stored UTC {@link LocalDateTime} as fixed-width UTC ISO-8601 text.
     *
     * @param timestamp the UTC timestamp value to format
     * @return the formatted UTC timestamp text
     * @throws NullPointerException when {@code timestamp} is {@code null}
     */
    public String format(LocalDateTime timestamp) {
        return formatter().format(toInstant(timestamp));
    }

    /**
     * Cuts an instant off at the precision.
     *
     * @param instant the instant to cut
     * @return the instant as it is stored and read back
     * @throws NullPointerException when {@code instant} is {@code null}
     */
    public Instant truncate(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return instant.truncatedTo(precision);
    }

    /**
     * The instant of the clock, cut off at the precision, so that a value made now equals the value read back from the column.
     *
     * @param clock the clock to read
     * @return the current instant at the precision
     * @throws NullPointerException when {@code clock} is {@code null}
     */
    public Instant now(Clock clock) {
        Objects.requireNonNull(clock, "clock");
        return truncate(clock.instant());
    }

    /**
     * Converts an instant into the UTC {@link LocalDateTime} for an ANSI {@code TIMESTAMP} column.
     *
     * @param instant the instant to convert
     * @return the UTC {@link LocalDateTime} at the precision
     * @throws NullPointerException when {@code instant} is {@code null}
     */
    public LocalDateTime toTimestamp(Instant instant) {
        return LocalDateTime.ofInstant(truncate(instant), ZoneOffset.UTC);
    }

    /**
     * Parses ISO-8601 UTC text and converts it into a UTC {@link LocalDateTime}.
     *
     * @param text the ISO-8601 UTC timestamp text
     * @return the UTC {@link LocalDateTime} at the precision
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws java.time.format.DateTimeParseException when {@code text} is not a valid ISO-8601 instant
     */
    public LocalDateTime toTimestamp(String text) {
        return toTimestamp(parse(text));
    }

    /**
     * Converts a nullable instant via {@link #toTimestamp(Instant)}.
     *
     * @param instant the instant to convert, or {@code null}
     * @return the UTC {@link LocalDateTime}, or {@code null} when {@code instant} is {@code null}
     */
    public @Nullable LocalDateTime toTimestampOrNull(@Nullable Instant instant) {
        return instant == null ? null : toTimestamp(instant);
    }

    /**
     * Parses an ISO-8601 UTC timestamp text into an {@link Instant}, with all the digits the text has.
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
     * Converts a stored UTC {@link LocalDateTime} back to an {@link Instant}, with all the digits the value has.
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
     * Converts a nullable stored UTC {@link LocalDateTime} via {@link #toInstant(LocalDateTime)}.
     *
     * @param timestamp the UTC timestamp value, or {@code null}
     * @return the corresponding {@link Instant}, or {@code null} when {@code timestamp} is {@code null}
     */
    public static @Nullable Instant toInstantOrNull(@Nullable LocalDateTime timestamp) {
        return timestamp == null ? null : toInstant(timestamp);
    }
}
