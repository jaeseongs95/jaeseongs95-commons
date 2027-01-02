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

    /**
     * Declares a migration history target.
     *
     * @param schema the schema of the history tables, matching {@code [A-Za-z_][A-Za-z0-9_]*}
     * @param table the history table, matching {@code [A-Za-z_][A-Za-z0-9_]*}; the statement progress is kept in {@code <table>_progress}
     * @param location the non-blank classpath folder of the scripts, for example {@code db/main}
     * @throws IllegalArgumentException if {@code schema} or {@code table} is {@code null} or does not match {@code [A-Za-z_][A-Za-z0-9_]*}, or if {@code location} is {@code null} or blank
     */
    public MigrationTarget(@Untainted String schema, @Untainted String table, String location) {
        this.schema = requireIdentifier(schema, "schema");
        this.table = requireIdentifier(table, "table");
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("Migration location must not be null or blank.");
        }
        this.location = location;
        this.qualified = this.schema + "." + this.table;
        this.progressName = this.table + "_progress";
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
}
