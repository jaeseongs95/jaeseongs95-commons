// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.base.Timestamps;

/** The runner of the tests, over one connection of the test's own. */
final class Migrators {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-01T10:00:00.123456789Z"), ZoneOffset.UTC);
    static final MigrationOptions OPTIONS = MigrationOptions.of("Example", new Timestamps(ChronoUnit.MICROS));

    private Migrators() {
    }

    static HistoryMigrator on(Connection connection) {
        return on(connection, OPTIONS);
    }

    static HistoryMigrator on(Connection connection, MigrationOptions options) {
        return over(new SingleConnectionDataSource(connection, true), options);
    }

    static HistoryMigrator over(DataSource dataSource, MigrationOptions options) {
        return new HistoryMigrator(dataSource, new DataSourceTransactionManager(dataSource), CLOCK, options);
    }

    /** What another server does at this moment: on a thread of its own, which is in no transaction of this one. */
    static <T> T elsewhere(Supplier<T> action) {
        return CompletableFuture.supplyAsync(action).join();
    }
}
