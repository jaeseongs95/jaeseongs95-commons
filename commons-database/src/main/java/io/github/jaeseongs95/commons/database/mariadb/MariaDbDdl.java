// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mariadb;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * MariaDB's DDL. A DDL statement commits the open transaction; {@code AUTO_INCREMENT} moves past an inserted value by itself; the CASCADE of old scripts is left out, as
 * for MySQL, which refuses a CHECK on a column that a foreign key with a referential action uses. The unnamed CHECKs of each table are numbered from 1, so a name alone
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
     * Restates the column definition with {@code NOT NULL} using {@code MODIFY COLUMN}; returns an empty list when the column is already {@code NOT NULL}.
     */
    @Override
    public List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column current = DdlSyntax.columnNamed(table, column, currentColumns);
        if (DdlSyntax.hasNotNull(current.definition())) {
            return List.of();
        }
        return List.of("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + current.definition() + " NOT NULL");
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
    public boolean keepsCascade() {
        return false;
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
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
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
}
