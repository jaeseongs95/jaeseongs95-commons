// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;

import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;

import io.github.jaeseongs95.commons.base.Timestamps;

/**
 * The one place where an {@link Instant} meets what a {@code TIMESTAMP} column holds, so that no other class of an application needs to name {@link LocalDateTime}. Everywhere
 * else a time is an {@code Instant}: the entities and the repositories of Spring Data JDBC carry {@code Instant}s, and these converters (registered with Spring Data JDBC by
 * its configuration, {@code userConverters()} of an {@code AbstractJdbcConfiguration} or {@code UtcTimestampConversions}) write and read the column. A {@code TIMESTAMP} column has no time zone; it holds the UTC fields of the instant, to the millisecond
 * ({@link Timestamps}).
 *
 * <p>Writing gives the driver a {@code LocalDateTime}, which it stores as it is, so the JVM's zone takes no part. Reading takes what Spring Data JDBC reads from the result set:
 * the driver's {@link Timestamp} of the column's fields. Spring Data JDBC asks the driver for a plain object (it has no place to ask for a {@code LocalDateTime}), so the driver builds
 * that {@code Timestamp} from the fields in the JVM's default zone, and {@link Timestamp#toLocalDateTime()} undoes exactly that, except for a wall time that does not exist in that zone
 * (the hour a daylight-saving change skips): the driver moves it before this class sees it, and nothing in a {@code Timestamp} can tell it back. The fields are UTC fields, so the
 * zone in which every stored value exists is UTC. That is the JVM's zone only when the process says so: the {@code -Duser.timezone=UTC} option does, and a process that does
 * not (a run from an IDE, a server started by hand) calls {@link #useUtcAsTheJvmZone()} as the first thing it does. It is not done here: the converters are made when the first
 * repository is used, after the process has opened other databases whose drivers keep the zone they started with, and a zone changed under them reads every time of theirs wrongly. A plain
 * query that reads a row itself asks the driver for the {@code LocalDateTime} directly ({@link #instant}), which no zone touches.
 */
public class UtcTimestampColumns {
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    /** Creates a helper component for reading and writing UTC {@code TIMESTAMP} columns. */
    public UtcTimestampColumns() {
    }

    /**
     * The conversions Spring Data JDBC needs for {@code Instant} properties and parameters. A list of instances because Spring Data JDBC takes converter objects, not beans:
     * {@code JdbcCustomConversions} is made once, by the configuration of Spring Data JDBC.
     *
     * @return immutable list containing the UTC writing and reading converters
     */
    public static List<Converter<?, ?>> converters() {
        return List.of(new ToColumn(), new FromColumn());
    }

    /**
     * The writing conversion alone, for an application that reads with Spring Data JDBC's own conversion of the driver's {@code Timestamp}, which is right where the session of the
     * database is a UTC one.
     *
     * @return converter from {@link Instant} to UTC {@link LocalDateTime}
     */
    public static Converter<Instant, LocalDateTime> toColumn() {
        return new ToColumn();
    }

    /**
     * Makes UTC the default zone of the JVM, so that the {@code Timestamp} the driver builds of a stored value has the stored fields whatever the machine's zone is. It is for the
     * first lines of a process, before any driver or database is opened: a driver (or an embedded database) that has read the zone keeps it. It changes what the JVM answers to "the
     * machine's zone" from then on, as the {@code -Duser.timezone=UTC} option does. Setting the zone that already is the default changes nothing.
     */
    public static void useUtcAsTheJvmZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
    }

    /**
     * The time a plain query read from a {@code TIMESTAMP} column; null for a null column.
     *
     * @param row the JDBC result set positioned on a row
     * @param column the {@code TIMESTAMP} column label
     * @return the UTC instant, or {@code null} when the column value is SQL NULL
     * @throws SQLException if reading the column fails
     */
    public @Nullable Instant instant(ResultSet row, String column) throws SQLException {
        return Timestamps.toInstantOrNull(row.getObject(column, LocalDateTime.class));
    }

    /**
     * The UTC fields bound to a plain {@code TIMESTAMP} column.
     *
     * @param instant the instant to convert
     * @return UTC {@link LocalDateTime} truncated to milliseconds
     */
    public LocalDateTime column(Instant instant) {
        return MILLIS.toTimestamp(instant);
    }

    /** The column value of an instant: its UTC fields. */
    @WritingConverter
    static final class ToColumn implements Converter<Instant, LocalDateTime> {
        @Override
        public LocalDateTime convert(Instant instant) {
            return MILLIS.toTimestamp(instant);
        }
    }

    /** The instant of a column value the driver handed over as a {@link Timestamp}. */
    @ReadingConverter
    static final class FromColumn implements Converter<Timestamp, Instant> {
        @Override
        public Instant convert(Timestamp column) {
            return Timestamps.toInstant(column.toLocalDateTime());
        }
    }
}
