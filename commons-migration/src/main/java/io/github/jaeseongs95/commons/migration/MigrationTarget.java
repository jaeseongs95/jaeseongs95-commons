// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import lombok.Getter;
import org.checkerframework.checker.tainting.qual.Untainted;

/**
 * One migration history: the schema and table that record its attempts, and the location of the scripts it records. A product declares each of its histories once, as a constant. The
 * schema and the table are written into SQL as they are given, so they are fixed names of the program and never text of a user. A database in use has these tables: another name finds
 * an empty history and applies every script again.
 */
public final class MigrationTarget {
    private final @Untainted String schema;
    private final @Untainted String table;
    @Getter
    private final String location;
    @Getter
    private final @Untainted String qualified;
    private final String readHistorySql;
    private final String publishSql;
    private final String claimSql;
    /** The statement progress of the scripts, kept only where the database commits a DDL statement at once. */
    private final @Untainted String progressName;
    private final @Untainted String progressQualified;
    private final String unfinishedSql;
    private final String readProgressSql;
    private final String startProgressSql;
    private final String restartProgressSql;
    private final String moveProgressSql;

    /**
     * @param schema the schema of the history tables, as the scripts write it, without quotes
     * @param table the history table; the statement progress is kept in {@code <table>_progress}
     * @param location the classpath folder of the scripts, for example {@code db/main}
     */
    public MigrationTarget(@Untainted String schema, @Untainted String table, String location) {
        this.schema = schema;
        this.table = table;
        this.location = location;
        this.qualified = schema + "." + table;
        this.readHistorySql = "SELECT version, attempt, script, digest, outcome FROM " + qualified + " ORDER BY version, attempt";
        this.publishSql = "UPDATE " + qualified + " SET outcome = ? WHERE version = ? AND attempt = ? AND script = ? AND digest = ? AND outcome = ?";
        this.claimSql = "INSERT INTO " + qualified + " (version, attempt, script, digest, applied_at, outcome) VALUES (?, ?, ?, ?, ?, ?)";
        this.progressName = table + "_progress";
        this.progressQualified = schema + "." + progressName;
        this.unfinishedSql = "SELECT version, digest, done_statements FROM " + progressQualified + " WHERE done_statements > 0";
        this.readProgressSql = "SELECT done_statements FROM " + progressQualified + " WHERE version = ?";
        this.startProgressSql = "INSERT INTO " + progressQualified + " (version, attempt, digest, done_statements) VALUES (?, ?, ?, 0)";
        this.restartProgressSql = "UPDATE " + progressQualified + " SET attempt = ?, digest = ? WHERE version = ?";
        this.moveProgressSql = "UPDATE " + progressQualified + " SET done_statements = ? WHERE version = ? AND done_statements = ?";
    }

    /** The schema of the history tables. */
    public @Untainted String schema() { return schema; }
    /** The history table, without its schema. */
    public @Untainted String table() { return table; }
    /** The table of the statement progress, without its schema. */
    public @Untainted String progressName() { return progressName; }
    @Untainted String progressQualified() { return progressQualified; }
    String readHistorySql() { return readHistorySql; }
    String publishSql() { return publishSql; }
    String claimSql() { return claimSql; }
    String unfinishedSql() { return unfinishedSql; }
    String readProgressSql() { return readProgressSql; }
    String startProgressSql() { return startProgressSql; }
    String restartProgressSql() { return restartProgressSql; }
    String moveProgressSql() { return moveProgressSql; }
}
