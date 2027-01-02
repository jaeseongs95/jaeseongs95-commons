// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.Serial;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** The instants of a range of calendar days in a time zone, both days included, as a date input of a browser gives them. */
public final class CalendarRange {

    /** The first day a range can name: of the years that ISO 8601 writes with four digits. */
    public static final LocalDate FIRST_DAY = LocalDate.of(1, 1, 1);

    /** The last day a range can name. */
    public static final LocalDate LAST_DAY = LocalDate.of(9999, 12, 31);

    private CalendarRange() {
    }

    /**
     * A range of instants.
     *
     * @param from the first instant of the range, {@code null} when it has no start
     * @param until the instant the range ends before, {@code null} when it has no end
     */
    public record Range(@Nullable Instant from, @Nullable Instant until) {
    }

    /** One of the two days of a range. */
    public enum Bound {
        /** The first day. */
        FROM,
        /** The last day. */
        TO
    }

    /** A day that a range cannot have: which one, and the days it can be. */
    public static final class OutOfRangeException extends IllegalArgumentException {
        @Serial
        private static final long serialVersionUID = 1L;

        private final Bound bound;
        private final LocalDate first;

        private OutOfRangeException(Bound bound, LocalDate first) {
            super("the day " + bound + " must be from " + first + " to " + LAST_DAY);
            this.bound = bound;
            this.first = first;
        }

        /**
         * The day that was refused.
         *
         * @return which one
         */
        public Bound bound() {
            return bound;
        }

        /**
         * The earliest day it can be; the latest is {@link CalendarRange#LAST_DAY}.
         *
         * @return {@link CalendarRange#FIRST_DAY}, or for the last day of a range that has a first day, that day
         */
        public LocalDate first() {
            return first;
        }
    }

    /**
     * The instants from the start of {@code from} until the start of the day after {@code to}, in the zone. A day that the zone starts later than midnight, or skips, is
     * taken as {@link LocalDate#atStartOfDay(ZoneId)} gives it.
     *
     * @param from the first day, or {@code null}
     * @param to the last day, or {@code null}
     * @param zone the zone of the days
     * @return the range
     * @throws OutOfRangeException when a day is outside {@link #FIRST_DAY} to {@link #LAST_DAY}, or {@code to} is before {@code from}
     * @throws NullPointerException when {@code zone} is {@code null}
     */
    public static Range of(@Nullable LocalDate from, @Nullable LocalDate to, ZoneId zone) {
        Objects.requireNonNull(zone, "zone");
        requireWithin(Bound.FROM, from, FIRST_DAY);
        requireWithin(Bound.TO, to, from == null ? FIRST_DAY : from);
        return new Range(from == null ? null : from.atStartOfDay(zone).toInstant(), to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private static void requireWithin(Bound bound, @Nullable LocalDate day, LocalDate first) {
        if (day != null && (day.isBefore(first) || day.isAfter(LAST_DAY))) {
            throw new OutOfRangeException(bound, first);
        }
    }
}
