// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * The database session and the JVM keep their clocks in UTC. The {@code TIMESTAMP} columns hold UTC values, which a person who reads them with the database's own tools takes
 * as the database's local time, and a driver builds some values in the zone of the JVM. No zone is set here: that is the user's setting. Both are asked, since a driver may
 * give each session the JVM's zone (pgjdbc, Oracle's), where the database's answer alone would not see another JVM zone as anything but a clock that is off.
 */
public final class DatabaseClock {
    /** Time zones differ by at least 15 minutes, so a minute tells UTC from another zone, and a clock that is minutes off is refused too. */
    public static final Duration DEFAULT_TOLERANCE = Duration.ofMinutes(1);
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    private DatabaseClock() {
    }

    /**
     * {@link #requireUtc(DataSource, Clock, Duration)} with {@link #DEFAULT_TOLERANCE}.
     *
     * @param dataSource the database to ask
     * @param clock the UTC reference clock
     */
    public static void requireUtc(DataSource dataSource, Clock clock) {
        requireUtc(dataSource, clock, DEFAULT_TOLERANCE);
    }

    /**
     * Refuses a JVM that is not in UTC, and a database whose session's local time is {@code tolerance} or more away from the UTC time of {@code clock}. A connection that is
     * in the caller's transaction is not rolled back.
     *
     * @param dataSource the database to ask
     * @param clock the UTC reference clock
     * @param tolerance how far the two clocks may be apart
     * @throws DatabaseException {@link DatabaseFailure#DB_TIME_ZONE_NOT_UTC}, or a mapped store failure when the probe fails
     */
    public static void requireUtc(DataSource dataSource, Clock clock, Duration tolerance) {
        requireUtcJvm();
        Probes.ask(dataSource, connection -> {
            String query = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect().databaseTimeProbe();
            List<@Nullable LocalDateTime> local;
            try {
                local = DataSourceFactory.checkClient(connection).sql(query).query((row, _) -> readProbe(row)).list();
            } catch (DataAccessException failure) {
                throw SqlErrors.map(failure, false);
            }
            LocalDateTime time = local.isEmpty() ? null : local.getFirst();
            if (time == null) {
                throw new DatabaseException(DatabaseFailure.STORE_FAILURE, "The database's clock probe returned no value.");
            }
            Duration offset = Duration.between(clock.instant(), Timestamps.toInstant(time));
            if (offset.abs().compareTo(tolerance) >= 0) {
                throw new DatabaseException(DatabaseFailure.DB_TIME_ZONE_NOT_UTC,
                        "The database's clock is not in UTC: it reads " + time + " at " + MILLIS.format(clock.instant()) + ". Set the database's time zone to UTC.");
            }
            return time;
        });
    }

    /**
     * Refuses a JVM whose default zone is not at UTC's offset all year.
     *
     * @throws DatabaseException {@link DatabaseFailure#DB_TIME_ZONE_NOT_UTC}
     */
    public static void requireUtcJvm() {
        requireUtcZone(ZoneId.systemDefault());
    }

    /** The first of January and of July: a zone with daylight saving is at UTC's offset for one of them at most. */
    static void requireUtcZone(ZoneId zone) {
        int year = Year.now(ZoneOffset.UTC).getValue();
        for (Month month : new Month[] {Month.JANUARY, Month.JULY}) {
            if (!zone.getRules().getOffset(LocalDateTime.of(year, month, 1, 0, 0)).equals(ZoneOffset.UTC)) {
                throw new DatabaseException(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, "The JVM's time zone " + zone + " is not UTC. Start the JVM with -Duser.timezone=UTC.");
            }
        }
    }

    private static @Nullable LocalDateTime readProbe(ResultSet row) throws SQLException {
        LocalDateTime value = row.getObject(1, LocalDateTime.class);
        return row.wasNull() ? null : value;
    }
}
