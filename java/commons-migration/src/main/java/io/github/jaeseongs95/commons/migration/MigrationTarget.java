// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * One migration history: the schema and table that record its attempts, and the location of the scripts it records. A product declares each of its histories once, as a constant. The
 * schema and the table are written into SQL as they are given, so they are fixed names of the program and never text of a user. A database in use has these tables: another name finds
 * an empty history and applies every script again.
 */
public final class MigrationTarget {
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final @Untainted String schema;
    private final @Untainted String table;
    private final String location;
    private final @Untainted String qualified;
    /** The statement progress of the scripts, kept only where the database commits a DDL statement at once. */
    private final @Untainted String progressName;
    /** The row a run holds to the end, kept only where the database commits a DDL statement at once. */
    private final @Untainted String lockName;
    /** The longest history table name: the primary key of the progress table, {@code pk_<table>_progress}, has 12 characters more and no name may pass the 63 of PostgreSQL. */
    private static final int MAX_TABLE_LENGTH = 63 - "pk__progress".length();

    /**
     * Declares a migration history target.
     *
     * @param schema the schema of the history tables, matching {@code [A-Za-z_][A-Za-z0-9_]*}
     * @param table the history table, matching {@code [A-Za-z_][A-Za-z0-9_]*}, of at most 51 characters; the statement progress is kept in {@code <table>_progress} and the run
     *     lock in {@code <table>_lock}
     * @param location the non-blank classpath folder of the scripts, for example {@code db/main}
     * @throws IllegalArgumentException if {@code schema} or {@code table} is {@code null} or does not match {@code [A-Za-z_][A-Za-z0-9_]*}, if {@code table} is longer than
     *     51 characters, or if {@code location} is {@code null} or blank
     */
    public MigrationTarget(@Untainted String schema, @Untainted String table, @Nullable String location) {
        this.schema = requireIdentifier(schema, "schema");
        this.table = requireIdentifier(table, "table");
        if (this.table.length() > MAX_TABLE_LENGTH) {
            throw new IllegalArgumentException("A migration table name has at most " + MAX_TABLE_LENGTH + " characters, so that the names of its keys fit every database: " + table);
        }
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("Migration location must not be null or blank.");
        }
        this.location = location;
        this.qualified = this.schema + "." + this.table;
        this.progressName = this.table + "_progress";
        this.lockName = this.table + "_lock";
    }

    private static @Untainted String requireIdentifier(@Nullable @Untainted String value, String name) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid migration " + name + " identifier: " + value);
        }
        return value;
    }

    /**
     * The schema of the history tables.
     *
     * @return the schema name
     */
    public @Untainted String schema() { return schema; }

    /**
     * The history table, without its schema.
     *
     * @return the history table name
     */
    public @Untainted String table() { return table; }

    /**
     * The classpath location of the migration scripts.
     *
     * @return the classpath folder
     */
    public String location() { return location; }

    /**
     * The schema-qualified history table name ({@code schema.table}).
     *
     * @return the qualified table name
     */
    public @Untainted String qualified() { return qualified; }

    /**
     * The table of the statement progress, without its schema.
     *
     * @return the progress table name
     */
    public @Untainted String progressName() { return progressName; }

    /**
     * The table of the row a run locks, without its schema. It is made only where the database commits a DDL statement at once.
     *
     * @return the lock table name
     */
    public @Untainted String lockName() { return lockName; }
}
