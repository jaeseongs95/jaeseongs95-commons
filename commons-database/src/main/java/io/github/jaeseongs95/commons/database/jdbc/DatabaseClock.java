// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * The database keeps its clock in UTC. The {@code TIMESTAMP} columns hold UTC values, which a person who reads them with the database's own tools takes as the database's
 * local time, so a database in another zone is refused. The zone of a session or of the database is not set here: that is the user's setting.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DatabaseClock {
    /** Time zones differ by at least this much; a smaller difference is two clocks that do not agree, not another zone. */
    private static final Duration ZONE_STEP = Duration.ofMinutes(15);

    /**
     * Compares the database's local time with the UTC time of {@code clock}, where the database's answer is its own ({@link SqlDialect#databaseTimeProbe}).
     *
     * @throws DatabaseException {@link DatabaseFailure#DB_TIME_ZONE_NOT_UTC} when they differ by a time zone
     */
    public static void requireUtc(Connection connection, Clock clock) throws SQLException {
        Optional<String> query = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect().databaseTimeProbe();
        if (query.isEmpty()) {
            return;
        }
        LocalDateTime local = DataSourceFactory.checkClient(connection).sql(query.get()).query((row, _) -> row.getObject(1, LocalDateTime.class)).single();
        Duration offset = Duration.between(clock.instant(), Timestamps.toInstant(local));
        if (offset.abs().compareTo(ZONE_STEP) >= 0) {
            throw new DatabaseException(DatabaseFailure.DB_TIME_ZONE_NOT_UTC,
                    "The database's clock is not in UTC: it reads " + local + " at " + Timestamps.format(clock.instant()) + ". Set the database's time zone to UTC.");
        }
    }
}
