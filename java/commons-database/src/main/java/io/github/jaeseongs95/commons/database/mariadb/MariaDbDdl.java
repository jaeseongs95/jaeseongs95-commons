// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mariadb;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * MariaDB's DDL. A DDL statement commits the open transaction; {@code AUTO_INCREMENT} moves past an inserted value by itself; {@code ON DELETE CASCADE} is preserved as written.
 * The unnamed CHECKs of each table are numbered from 1, so a name alone
 * does not say which table it is of; MariaDB's own catalog has the table and the level beside the name.
 *
 * <p><a href="https://mariadb.com/docs/server/reference/sql-statements/transactions/sql-statements-that-cause-an-implicit-commit">implicit commit</a>,
 * <a href="https://mariadb.com/docs/server/reference/system-tables/information-schema/information-schema-tables/information-schema-check_constraints-table">CHECK_CONSTRAINTS</a>,
 * <a href="https://mariadb.com/docs/server/reference/sql-statements/data-definition/alter/alter-table">ALTER TABLE</a>.
 */
public final class MariaDbDdl implements DdlSyntax {
    /** Singleton instance for MariaDB DDL syntax. */
    public static final MariaDbDdl INSTANCE = new MariaDbDdl();

    private MariaDbDdl() {
    }

    @Override
    public boolean needsColumnMetadataForSetNotNull() {
        return true;
    }

    /**
     * MariaDB's {@code information_schema.COLUMNS.COLUMN_DEFAULT} (and JDBC {@code COLUMN_DEF})
     * still doubles literal backslashes inside single-quoted defaults even when
     * {@code NO_BACKSLASH_ESCAPES} is active in {@code @@SESSION.sql_mode}, while keeping single
     * quotes doubled ({@code ''}). Under {@code NO_BACKSLASH_ESCAPES}, unescape {@code \\} to
     * {@code \} via {@code CHAR(92 USING utf8mb4)} so the SQL expression stays independent of the
     * session escaping mode and preserves the exact default value during table rebuilds or
     * {@code MODIFY COLUMN}.
     */
    @Override
    public Optional<@Untainted String> columnDefaultsQuery(@Untainted String schema, @Untainted String table) {
        return Optional.of("SELECT COLUMN_NAME, CASE WHEN COLUMN_DEFAULT IS NULL THEN NULL"
                + " WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' AND LEFT(COLUMN_DEFAULT, 1) = '''' AND RIGHT(COLUMN_DEFAULT, 1) = ''''"
                + " THEN REPLACE(COLUMN_DEFAULT, CONCAT(CHAR(92 USING utf8mb4), CHAR(92 USING utf8mb4)), CHAR(92 USING utf8mb4))"
                + " ELSE COLUMN_DEFAULT END FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '" + schema + "' AND TABLE_NAME = '" + table + "'");
    }

    @Override
    public Optional<@Untainted String> columnDefaultsQuery() {
        return Optional.of("SELECT COLUMN_NAME, CASE WHEN COLUMN_DEFAULT IS NULL THEN NULL"
                + " WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' AND LEFT(COLUMN_DEFAULT, 1) = '''' AND RIGHT(COLUMN_DEFAULT, 1) = ''''"
                + " THEN REPLACE(COLUMN_DEFAULT, CONCAT(CHAR(92 USING utf8mb4), CHAR(92 USING utf8mb4)), CHAR(92 USING utf8mb4))"
                + " ELSE COLUMN_DEFAULT END FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?");
    }

    /**
     * The catalog has what {@code MODIFY COLUMN} replaces, a check of the column among it
     * (<a href="https://mariadb.com/docs/server/reference/system-tables/information-schema/information-schema-tables/information-schema-columns-table">COLUMNS</a>). The comment
     * is written as a literal of doubled quotes, with doubled backslashes unless the session reads a backslash as a letter.
     */
    @Override
    public Optional<@Untainted String> columnRestatementQuery() {
        return Optional.of("SELECT c.COLUMN_NAME, c.COLUMN_TYPE, c.CHARACTER_SET_NAME, c.COLLATION_NAME, c.EXTRA,"
                + " CASE WHEN CHAR_LENGTH(c.COLUMN_COMMENT) = 0 THEN NULL ELSE CONCAT('''', REPLACE(CASE WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' THEN c.COLUMN_COMMENT"
                + " ELSE REPLACE(c.COLUMN_COMMENT, CHAR(92 USING utf8mb4), CONCAT(CHAR(92 USING utf8mb4), CHAR(92 USING utf8mb4))) END, '''', ''''''), '''') END,"
                + " k.CHECK_CLAUSE, NULL FROM information_schema.COLUMNS c LEFT JOIN information_schema.CHECK_CONSTRAINTS k ON k.CONSTRAINT_SCHEMA = c.TABLE_SCHEMA"
                + " AND k.TABLE_NAME = c.TABLE_NAME AND k.CONSTRAINT_NAME = c.COLUMN_NAME AND k.LEVEL = 'Column' WHERE c.TABLE_SCHEMA = ? AND c.TABLE_NAME = ?");
    }

    /**
     * Restates the column definition with {@code NOT NULL} using {@code MODIFY COLUMN}; returns an empty list when the column is already {@code NOT NULL}.
     */
    @Override
    public List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column current = DdlSyntax.columnNamed(table, column, currentColumns);
        if (DdlSyntax.hasNotNull(current.definition())) {
            return List.of();
        }
        return List.of("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + current.definition() + " NOT NULL" + current.trailing());
    }

    @Override
    public @Untainted String createIndex(IndexDefinition index) {
        return DdlSyntax.formatCreateIndex(index, false);
    }

    /** An index name belongs to its table (<a href="https://mariadb.com/docs/server/reference/sql-statements/data-definition/drop/drop-index">DROP INDEX</a>). */
    @Override
    public @Untainted String dropIndex(@Untainted String schema, @Untainted String table, @Untainted String index) {
        return "DROP INDEX " + index + " ON " + schema + "." + table;
    }

    @Override
    public @Untainted String dropIndex(IndexRef index) {
        Objects.requireNonNull(index, "index");
        return index.schema() != null
                ? "DROP INDEX " + index.name() + " ON " + index.schema() + "." + index.table()
                : "DROP INDEX " + index.name() + " ON " + index.table();
    }

    @Override
    public boolean escapesBackslashInStringLiterals() {
        return true;
    }

    @Override
    public Optional<@Untainted String> sessionBackslashEscapesQuery() {
        return Optional.of("SELECT CASE WHEN LOCATE('NO_BACKSLASH_ESCAPES', @@SESSION.sql_mode) > 0 THEN 0 ELSE 1 END");
    }

    @Override
    public boolean ddlCommitsImmediately() {
        return true;
    }

    @Override
    public @Untainted String checksQuery(@Untainted String schema) {
        return "SELECT table_name, constraint_name, check_clause FROM information_schema.check_constraints "
                + "WHERE constraint_schema = '" + schema + "' AND level = 'Table' ORDER BY table_name, constraint_name";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next) {
        return Optional.empty();
    }

    /**
     * The length is asked, not {@code = ''}: under a {@code PAD SPACE} collation the shorter text is padded with spaces before comparing, so a text of spaces equals the empty
     * text, and the collation is the schema's (<a href="https://mariadb.com/docs/server/reference/data-types/string-data-types/char">CHAR, trailing spaces</a>).
     */
    @Override
    public @Untainted String emptyText(@Untainted String expression) {
        return "CHAR_LENGTH(" + expression + ") = 0";
    }

    @Override
    public boolean schemaIsDatabase() {
        return true;
    }

    @Override
    public @Untainted String dropForeignKey(@Untainted String table, @Untainted String key) {
        return "ALTER TABLE " + table + " DROP FOREIGN KEY " + key;
    }

    // https://dev.mysql.com/doc/refman/8.4/en/create-database.html
    @Override
    public Optional<@Untainted String> databaseDefaultsQuery() {
        return Optional.of("SELECT default_character_set_name, default_collation_name FROM information_schema.schemata WHERE schema_name = DATABASE()");
    }

    @Override
    public Optional<@Untainted String> createDatabase(@Untainted String name, @Untainted String characterSet, @Untainted String collation) {
        return Optional.of("CREATE DATABASE " + name + " CHARACTER SET " + characterSet + " COLLATE " + collation);
    }

    // https://dev.mysql.com/doc/refman/8.4/en/drop-database.html
    @Override
    public List<@Untainted String> dropDatabase(@Untainted String name) {
        return List.of("DROP DATABASE " + name);
    }

    @Override
    public Optional<@Untainted String> databaseNamesQuery() {
        return Optional.of("SELECT schema_name FROM information_schema.schemata");
    }
}
