// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseClock;

/**
 * The one place where an {@link Instant} meets what a {@code TIMESTAMP} column holds, so that no other class of an application needs to name {@link LocalDateTime}. Everywhere
 * else a time is an {@code Instant}: the entities and the repositories of Spring Data JDBC carry {@code Instant}s, and these converters (registered with Spring Data JDBC by
 * its configuration, {@code userConverters()} of an {@code AbstractJdbcConfiguration} or {@code UtcTimestampConversions}) write and read the column. A {@code TIMESTAMP} column has
 * no time zone; it holds the UTC fields of the instant, cut to the precision of the application's columns ({@link Timestamps}), which the application states: there is no default,
 * since a precision below that of a column loses digits without a word.
 *
 * <p>Writing gives the driver a {@code LocalDateTime}, which it stores as it is, so the JVM's zone takes no part. Reading takes what Spring Data JDBC reads from the result set,
 * which is a plain object (it has no place to ask for a {@code LocalDateTime}). Some drivers hand over a {@code LocalDateTime} (MySQL's for a {@code DATETIME}), which is read as
 * UTC. Others hand over a {@link Timestamp} built from the fields in the JVM's default zone, and {@link Timestamp#toLocalDateTime()} undoes exactly that, except for a wall time
 * that does not exist in that zone (the hour a daylight-saving change skips): the driver moves it before this class sees it, and nothing in a {@code Timestamp} can tell it back.
 * The fields are UTC fields, so the zone in which every stored value exists is UTC. That is the JVM's zone only when the process says so: the {@code -Duser.timezone=UTC} option
 * does, and a process that does not (a run from an IDE, a server started by hand) calls {@link DatabaseClock#useUtcAsTheJvmZone()} as the first thing it does. It is not done here: the
 * converters are made when the first repository is used, after the process has opened other databases whose drivers keep the zone they started with, and a zone changed under them
 * reads every time of theirs wrongly. A plain query that reads a row itself asks the driver for the {@code LocalDateTime} directly ({@link #instant}), which no zone touches.
 *
 * <p>What Spring Data JDBC hands these converters for a {@code TIMESTAMP} column, which it reads with {@code JdbcUtils.getResultSetValue}:
 * <table>
 *   <caption>The class per driver</caption>
 *   <tr><th>Driver</th><th>{@code getObject} gives</th><th>the converter gets</th></tr>
 *   <tr><td>PostgreSQL, MariaDB, SQL Server, Db2, H2</td><td>{@link Timestamp}</td><td>{@link Timestamp}</td></tr>
 *   <tr><td>MySQL</td><td>{@link LocalDateTime} for {@code DATETIME}, {@link Timestamp} for {@code TIMESTAMP}</td><td>the same</td></tr>
 *   <tr><td>Oracle</td><td>{@code oracle.sql.TIMESTAMP}</td><td>{@link Timestamp}: {@code JdbcUtils} asks that class for {@code getTimestamp}</td></tr>
 * </table>
 */
public class UtcTimestampColumns {
    private final Timestamps timestamps;

    /**
     * Creates a helper for reading and writing UTC {@code TIMESTAMP} columns.
     *
     * @param timestamps the precision of the columns
     */
    public UtcTimestampColumns(Timestamps timestamps) {
        this.timestamps = Objects.requireNonNull(timestamps, "timestamps");
    }

    /**
     * The conversions Spring Data JDBC needs for {@code Instant} properties and parameters. A list of instances because Spring Data JDBC takes converter objects, not beans:
     * {@code JdbcCustomConversions} is made once, by the configuration of Spring Data JDBC.
     *
     * @param timestamps the precision of the columns
     * @return immutable list containing the UTC writing converter and the reading converters of a {@code Timestamp} and of a {@code LocalDateTime}
     */
    public static List<Converter<?, ?>> converters(Timestamps timestamps) {
        return List.of(toColumn(timestamps), new FromTimestamp(), new FromLocalDateTime());
    }

    /**
     * The writing conversion alone, for an application that reads with Spring Data JDBC's own conversion of the driver's {@code Timestamp}, which is right where the session of the
     * database is a UTC one.
     *
     * @param timestamps the precision of the columns
     * @return converter from {@link Instant} to UTC {@link LocalDateTime}
     */
    public static Converter<Instant, LocalDateTime> toColumn(Timestamps timestamps) {
        return new ToColumn(Objects.requireNonNull(timestamps, "timestamps"));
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
     * The time in a column that is {@code NOT NULL}.
     *
     * @param row the JDBC result set positioned on a row
     * @param column the {@code TIMESTAMP} column label
     * @return the UTC instant
     * @throws SQLException if reading the column fails
     * @throws NullPointerException naming the column when its value is SQL NULL
     */
    public Instant presentInstant(ResultSet row, String column) throws SQLException {
        return Objects.requireNonNull(instant(row, column), column);
    }

    /**
     * The UTC fields bound to a plain {@code TIMESTAMP} column.
     *
     * @param instant the instant to convert
     * @return UTC {@link LocalDateTime} cut to the precision of the columns
     */
    public LocalDateTime column(Instant instant) {
        return timestamps.toTimestamp(instant);
    }

    /** The column value of an instant: its UTC fields. */
    @WritingConverter
    static final class ToColumn implements Converter<Instant, LocalDateTime> {
        private final Timestamps timestamps;

        ToColumn(Timestamps timestamps) {
            this.timestamps = timestamps;
        }

        @Override
        public LocalDateTime convert(Instant instant) {
            return timestamps.toTimestamp(instant);
        }
    }

    /** The instant of a column value the driver handed over as a {@link Timestamp}. */
    @ReadingConverter
    static final class FromTimestamp implements Converter<Timestamp, Instant> {
        @Override
        public Instant convert(Timestamp column) {
            return Timestamps.toInstant(column.toLocalDateTime());
        }
    }

    /** The instant of a column value the driver handed over as a {@link LocalDateTime}; without this, Spring Data would read it in the JVM's zone. */
    @ReadingConverter
    static final class FromLocalDateTime implements Converter<LocalDateTime, Instant> {
        @Override
        public Instant convert(LocalDateTime column) {
            return Timestamps.toInstant(column);
        }
    }
}
