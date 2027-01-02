// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mysql;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * MySQL's DDL. A DDL statement commits the open transaction; {@code AUTO_INCREMENT} moves past an inserted value by itself; {@code ON DELETE CASCADE} is preserved as written.
 *
 * <p><a href="https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html">implicit commit</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/create-table-check-constraints.html">CHECK constraints</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/information-schema-check-constraints-table.html">CHECK_CONSTRAINTS</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html">AUTO_INCREMENT</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/alter-table.html">ALTER TABLE</a>.
 */
public final class MySqlDdl implements DdlSyntax {
    /** Singleton instance for MySQL DDL syntax. */
    public static final MySqlDdl INSTANCE = new MySqlDdl();

    private MySqlDdl() {
    }

    /**
     * The text of an expression default as it can be run again. The catalog holds it escaped once more than the expression is written: a backslash before every backslash and
     * quote ({@code _utf8mb4\'a\'}, <a href="https://bugs.mysql.com/bug.php?id=100607">MySQL bug 100607</a>). The two escapes are undone with {@code CHAR} codes, which
     * every {@code sql_mode} reads alike; an escaped backslash is first set aside as the character 0, which the escaped text cannot hold.
     */
    private static final String UNESCAPED_DEFAULT = "REPLACE(REPLACE(REPLACE(COLUMN_DEFAULT, CONCAT(CHAR(92 USING utf8mb4), CHAR(92 USING utf8mb4)), CHAR(0 USING utf8mb4)),"
            + " CONCAT(CHAR(92 USING utf8mb4), CHAR(39 USING utf8mb4)), CHAR(39 USING utf8mb4)), CHAR(0 USING utf8mb4), CHAR(92 USING utf8mb4))";

    @Override
    public boolean needsColumnMetadataForSetNotNull() {
        return true;
    }

    /**
     * Connector/J gives {@code COLUMN_DEF} as {@code information_schema.COLUMNS.COLUMN_DEFAULT} holds it: a text value without its quotes, so that the text {@code uuid()} and the
     * expression {@code (uuid())} read the same. The column's {@code EXTRA} tells them apart (<a href="https://dev.mysql.com/doc/refman/8.4/en/information-schema-columns-table.html">COLUMNS</a>):
     * an expression ({@code DEFAULT_GENERATED}) has its catalog escapes undone and is put in parentheses, which every type takes
     * (<a href="https://dev.mysql.com/doc/refman/8.4/en/data-type-defaults.html">data type default values</a>); a BIT value is a literal already ({@code b'1'}); any other value is
     * quoted as the session reads text: {@code QUOTE} escapes with backslashes, which {@code NO_BACKSLASH_ESCAPES} reads as letters, so then only the quotes are doubled.
     */
    @Override
    public Optional<@Untainted String> columnDefaultsQuery(@Untainted String schema, @Untainted String table) {
        return Optional.of("SELECT COLUMN_NAME, CASE WHEN COLUMN_DEFAULT IS NULL THEN NULL"
                + " WHEN EXTRA LIKE '%DEFAULT_GENERATED%' THEN CONCAT('(', " + UNESCAPED_DEFAULT + ", ')')"
                + " WHEN DATA_TYPE = 'bit' THEN COLUMN_DEFAULT"
                + " WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' THEN CONCAT('''', REPLACE(COLUMN_DEFAULT, '''', ''''''), '''')"
                + " ELSE QUOTE(COLUMN_DEFAULT) END FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '" + schema + "' AND TABLE_NAME = '" + table + "'");
    }

    @Override
    public Optional<@Untainted String> columnDefaultsQuery() {
        return Optional.of("SELECT COLUMN_NAME, CASE WHEN COLUMN_DEFAULT IS NULL THEN NULL"
                + " WHEN EXTRA LIKE '%DEFAULT_GENERATED%' THEN CONCAT('(', " + UNESCAPED_DEFAULT + ", ')')"
                + " WHEN DATA_TYPE = 'bit' THEN COLUMN_DEFAULT"
                + " WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' THEN CONCAT('''', REPLACE(COLUMN_DEFAULT, '''', ''''''), '''')"
                + " ELSE QUOTE(COLUMN_DEFAULT) END FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?");
    }

    /**
     * The catalog has what {@code MODIFY COLUMN} replaces (<a href="https://dev.mysql.com/doc/refman/8.4/en/information-schema-columns-table.html">COLUMNS</a>). The comment is
     * written as a literal of doubled quotes, with doubled backslashes unless the session reads a backslash as a letter.
     */
    @Override
    public Optional<@Untainted String> columnRestatementQuery() {
        return Optional.of("SELECT COLUMN_NAME, COLUMN_TYPE, CHARACTER_SET_NAME, COLLATION_NAME, EXTRA,"
                + " CASE WHEN CHAR_LENGTH(COLUMN_COMMENT) = 0 THEN NULL ELSE CONCAT('''', REPLACE(CASE WHEN @@SESSION.sql_mode LIKE '%NO_BACKSLASH_ESCAPES%' THEN COLUMN_COMMENT"
                + " ELSE REPLACE(COLUMN_COMMENT, CHAR(92 USING utf8mb4), CONCAT(CHAR(92 USING utf8mb4), CHAR(92 USING utf8mb4))) END, '''', ''''''), '''') END,"
                + " NULL, SRS_ID FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?");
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

    /** An index name belongs to its table (<a href="https://dev.mysql.com/doc/refman/8.4/en/drop-index.html">DROP INDEX</a>). */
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
        return "SELECT tc.table_name, tc.constraint_name, cc.check_clause FROM information_schema.table_constraints tc "
                + "JOIN information_schema.check_constraints cc ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name "
                + "WHERE tc.constraint_schema = '" + schema + "' AND tc.constraint_type = 'CHECK' ORDER BY tc.table_name, tc.constraint_name";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next) {
        return Optional.empty();
    }

    /**
     * The length is asked, not {@code = ''}: under a {@code PAD SPACE} collation the shorter text is padded with spaces before comparing, so a text of spaces equals the empty
     * text, and the collation is the schema's (<a href="https://dev.mysql.com/doc/refman/8.4/en/charset-binary-collations.html#charset-binary-collations-trailing-space-comparisons">trailing space handling in comparisons</a>).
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
