// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mysql;

import java.util.List;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * MySQL's DDL. A DDL statement commits the open transaction; {@code AUTO_INCREMENT} moves past an inserted value by itself; MySQL refuses a CHECK on a column that a
 * foreign key with a referential action uses, so the CASCADE of old scripts is left out.
 *
 * <p><a href="https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html">implicit commit</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/create-table-check-constraints.html">CHECK constraints</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/information-schema-check-constraints-table.html">CHECK_CONSTRAINTS</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html">AUTO_INCREMENT</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/alter-table.html">ALTER TABLE</a>.
 */
public final class MySqlDdl implements DdlSyntax {
    public static final MySqlDdl INSTANCE = new MySqlDdl();

    private MySqlDdl() {
    }

    /** An index name belongs to its table (<a href="https://dev.mysql.com/doc/refman/8.4/en/drop-index.html">DROP INDEX</a>). */
    @Override
    public List<String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column current = DdlSyntax.columnNamed(table, column, currentColumns);
        return List.of("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + current.definition() + " NOT NULL");
    }

    @Override
    public @Untainted String dropIndex(@Untainted String schema, @Untainted String table, @Untainted String index) {
        return "DROP INDEX " + index + " ON " + schema + "." + table;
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
        return "SELECT tc.table_name, tc.constraint_name, cc.check_clause FROM information_schema.table_constraints tc "
                + "JOIN information_schema.check_constraints cc ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name "
                + "WHERE tc.constraint_schema = '" + schema + "' AND tc.constraint_type = 'CHECK' ORDER BY tc.table_name, tc.constraint_name";
    }

    @Override
    public Optional<String> identityRestart(String table, String column, long next) {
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
}
