// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** What the store tests share: the objects of one database, and tables of names of their own that are dropped when the test ends. */
final class StoreDatabase implements AutoCloseable {
    /** Only a failure reaches it. */
    static final Duration LIMIT = Duration.ofSeconds(120);
    static final Instant BASE = Instant.parse("2026-12-10T10:00:00Z");

    final DatabaseLease lease;
    final JdbcTemplate template;
    final JdbcClient jdbc;
    final ConnectedDialect dialect;
    final UtcTimestampColumns columns = new UtcTimestampColumns(new Timestamps(ChronoUnit.MILLIS));
    private final List<String> tables = new ArrayList<>();

    StoreDatabase(DatabaseLease lease) {
        this.lease = lease;
        this.template = new JdbcTemplate(lease.owner());
        this.jdbc = JdbcClient.create(template);
        this.dialect = new ConnectedDialect(lease.owner());
    }

    ColumnTypes types() {
        return lease.product().columnTypes();
    }

    @Untainted String text(@Untainted int length) {
        return types().varcharType(length);
    }

    @Untainted String time() {
        return types().timestampType();
    }

    @Untainted String number() {
        return types().bigintType();
    }

    /** Creates a table of a new name. */
    @Untainted String table(@Untainted String prefix, @Untainted String definition) {
        @Untainted long suffix = UUID.randomUUID().getMostSignificantBits() >>> 16;
        String name = prefix + "_" + suffix;
        committed().sql("CREATE TABLE " + name + " (" + definition + ")").update();
        tables.add(name);
        return name;
    }

    /** Statements that are committed at once, for what a test prepares and reads. */
    JdbcClient committed() {
        return TestSql.client(lease.owner());
    }

    LocalDateTime at(Instant instant) {
        return columns.column(instant);
    }

    /** Runs the work in a transaction of its own (or the one of the thread), as the product does. */
    <T> T tx(Supplier<T> work) {
        return TestSql.on(lease.owner()).inTransaction(work);
    }

    /** {@link #tx} for an answer of yes or no, so that an assertion names one type. */
    boolean yes(BooleanSupplier work) {
        return tx(work::getAsBoolean);
    }

    int count(IntSupplier work) {
        return tx(work::getAsInt);
    }

    long total(LongSupplier work) {
        return tx(work::getAsLong);
    }

    void run(Runnable work) {
        TestSql.on(lease.owner()).inTransaction(work);
    }

    DatabaseTransactionManager manager() {
        return new DatabaseTransactionManager(lease.owner());
    }

    @Override
    public void close() {
        // PURGE: Oracle would keep a dropped table in the recycle bin.
        String purge = lease.product() == DatabaseProduct.ORACLE ? " PURGE" : "";
        tables.forEach(table -> committed().sql("DROP TABLE " + table + purge).update());
    }
}
