// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * The database keeps its clock in UTC. The {@code TIMESTAMP} columns hold UTC values, which a person who reads them with the database's own tools takes as the database's
 * local time, so a database in another zone is refused. The zone of a session or of the database is not set here: that is the user's setting.
 */
public final class DatabaseClock {
    /** Time zones differ by at least this much; a smaller difference is two clocks that do not agree, not another zone. */
    private static final Duration ZONE_STEP = Duration.ofMinutes(15);
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    private DatabaseClock() {
    }

    /**
     * Compares the database's local time with the UTC time of {@code clock}, where the database's answer is its own ({@link SqlDialect#databaseTimeProbe}).
     *
     * @param connection the open JDBC connection to probe
     * @param clock the UTC reference clock
     * @throws DatabaseException {@link DatabaseFailure#DB_TIME_ZONE_NOT_UTC} when they differ by a time zone, or a mapped store failure when the probe fails
     * @throws SQLException when inspecting connection metadata or transaction state fails
     */
    public static void requireUtc(Connection connection, Clock clock) throws SQLException {
        Optional<String> query = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect().databaseTimeProbe();
        if (query.isEmpty()) {
            return;
        }
        Optional<LocalDateTime> local;
        try {
            local = DataSourceFactory.checkClient(connection).sql(query.get())
                    .query((row, _) -> Optional.ofNullable(readProbe(row))).single();
        } catch (DataAccessException failure) {
            try {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                }
            } catch (SQLException rollbackFailed) {
                failure.addSuppressed(rollbackFailed);
            }
            throw SqlErrors.map(failure, false);
        }
        if (!connection.getAutoCommit()) {
            connection.rollback();
        }
        if (local.isEmpty()) {
            throw new DatabaseException(DatabaseFailure.STORE_FAILURE, "The database's clock probe returned no value.");
        }
        LocalDateTime time = local.get();
        Duration offset = Duration.between(clock.instant(), Timestamps.toInstant(time));
        if (offset.abs().compareTo(ZONE_STEP) >= 0) {
            throw new DatabaseException(DatabaseFailure.DB_TIME_ZONE_NOT_UTC,
                    "The database's clock is not in UTC: it reads " + time + " at " + MILLIS.format(clock.instant()) + ". Set the database's time zone to UTC.");
        }
    }

    private static @Nullable LocalDateTime readProbe(ResultSet row) throws SQLException {
        LocalDateTime value = row.getObject(1, LocalDateTime.class);
        return row.wasNull() ? null : value;
    }
}
