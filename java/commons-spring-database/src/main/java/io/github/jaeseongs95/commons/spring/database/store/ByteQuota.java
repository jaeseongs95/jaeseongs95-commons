// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.util.List;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.Statements;

/**
 * The one row that counts the bytes of a quota, those of open uploads and those kept. Writers that decide by the counts take {@link #lock()} first and so queue on the row.
 * The application owns the table and its row and judges the limit; the names are checked when the object is made and every value is bound. A statement joins the caller's
 * transaction and fails with Spring's exceptions.
 */
public final class ByteQuota {
    /**
     * The table of the quota.
     *
     * @param name the table, with or without its schema
     * @param id the id of the row, an integer
     * @param revision a number each lock counts up
     * @param staging the bytes of open uploads
     * @param kept the bytes kept
     */
    public record Table(@Untainted String name, @Untainted String id, @Untainted String revision, @Untainted String staging, @Untainted String kept) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            List.of(id, revision, staging, kept).forEach(Statements::requireColumn);
        }
    }

    /**
     * The two counts.
     *
     * @param staging the bytes of open uploads
     * @param kept the bytes kept
     */
    public record Counters(long staging, long kept) {
    }

    private final JdbcClient jdbc;
    private final Table table;
    private final int rowId;

    /**
     * Creates the statements of one quota row.
     *
     * @param jdbc the client of the application's store
     * @param table the table
     * @param rowId the id of the row
     */
    public ByteQuota(JdbcClient jdbc, Table table, int rowId) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.table = Objects.requireNonNull(table, "table");
        this.rowId = rowId;
    }

    /**
     * Locks the row until the transaction ends.
     *
     * @return {@code false} when the row is not there
     */
    public boolean lock() {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.revision() + " = " + table.revision() + " + 1 WHERE " + table.id() + " = ?")
                .params(rowId).update() == 1;
    }

    /**
     * The counts; without {@link #lock()} they may be stale at once.
     *
     * @return the counts
     * @throws org.springframework.dao.EmptyResultDataAccessException if the row is not there
     */
    public Counters read() {
        return jdbc.sql("SELECT " + table.staging() + ", " + table.kept() + " FROM " + table.name() + " WHERE " + table.id() + " = ?")
                .params(rowId).query((row, _) -> new Counters(row.getLong(1), row.getLong(2))).single();
    }

    /**
     * Adds to the counts; a negative number releases.
     *
     * @param stagingDelta added to the bytes of open uploads
     * @param keptDelta added to the bytes kept
     * @return {@code false} when the row is not there
     */
    public boolean add(long stagingDelta, long keptDelta) {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.staging() + " = " + table.staging() + " + ?, " + table.kept() + " = " + table.kept() + " + ? WHERE "
                + table.id() + " = ?")
                .params(stagingDelta, keptDelta, rowId).update() == 1;
    }

    /**
     * Replaces the counts (a correction after counting anew).
     *
     * @param staging the bytes of open uploads
     * @param kept the bytes kept
     * @return {@code false} when the row is not there
     */
    public boolean set(long staging, long kept) {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.staging() + " = ?, " + table.kept() + " = ? WHERE " + table.id() + " = ?")
                .params(staging, kept, rowId).update() == 1;
    }
}
