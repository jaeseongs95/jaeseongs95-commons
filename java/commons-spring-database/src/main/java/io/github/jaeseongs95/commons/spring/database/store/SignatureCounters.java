// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/**
 * The signature counters of credentials (WebAuthn): the counter of a credential only grows, so a copy of an authenticator is found, unless the authenticator has no counter
 * and always says 0. The application owns the counter table and the table of the revoked credentials; the names are checked when the object is made and every value is bound.
 * A statement joins the caller's transaction and fails with Spring's exceptions.
 */
public final class SignatureCounters {
    /**
     * The counter table.
     *
     * @param name the table, with or without its schema
     * @param id the id of the credential
     * @param count the counter
     * @param updated when it was written
     */
    public record Table(@Untainted String name, @Untainted String id, @Untainted String count, @Untainted String updated) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            List.of(id, count, updated).forEach(Statements::requireColumn);
        }
    }

    /**
     * The table of the revoked credentials: a credential with a row there is revoked.
     *
     * @param name the table, with or without its schema
     * @param id the id of the credential
     */
    public record Revocations(@Untainted String name, @Untainted String id) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Revocations {
            Statements.requireTable(name);
            Statements.requireColumn(id);
        }
    }

    private final JdbcClient jdbc;
    private final UtcTimestampColumns columns;
    private final Table table;
    private final Revocations revocations;

    /**
     * Creates the statements of the counters.
     *
     * @param jdbc the client of the application's store
     * @param columns the conversion of its timestamp columns
     * @param table the counter table
     * @param revocations the table of the revoked credentials
     */
    public SignatureCounters(JdbcClient jdbc, UtcTimestampColumns columns, Table table, Revocations revocations) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.table = Objects.requireNonNull(table, "table");
        this.revocations = Objects.requireNonNull(revocations, "revocations");
    }

    /**
     * Inserts the counter of a new credential.
     *
     * @param id the credential
     * @param count the counter it was registered with
     * @param now the time of the call
     */
    public void start(String id, long count, Instant now) {
        jdbc.sql("INSERT INTO " + table.name() + " (" + table.id() + ", " + table.count() + ", " + table.updated() + ") VALUES (?, ?, ?)")
                .params(id, count, columns.column(now)).update();
    }

    /**
     * Writes the counter of a sign-in when it may follow the stored one: larger than it, or both 0. Concurrent sign-ins of one credential wait for each other on the one
     * {@code UPDATE}, so the later one is judged by what the earlier one left.
     *
     * @param id the credential
     * @param count the counter of the sign-in
     * @param now the time of the call
     * @return {@code false} for a negative count, one that does not follow, a revoked credential or one with no counter
     */
    public boolean advance(String id, long count, Instant now) {
        if (count < 0) {
            return false;
        }
        List<Object> parameters = new ArrayList<>(List.of(count, columns.column(now), id));
        String follows;
        if (count == 0) {
            follows = table.count() + " = 0";
        } else {
            follows = table.count() + " < ?";
            parameters.add(count);
        }
        parameters.add(id);
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.count() + " = ?, " + table.updated() + " = ? WHERE " + table.id() + " = ? AND " + follows
                + " AND NOT EXISTS (SELECT 1 FROM " + revocations.name() + " WHERE " + revocations.id() + " = ?)")
                .params(parameters).update() == 1;
    }
}
