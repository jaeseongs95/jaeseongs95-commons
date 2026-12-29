// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.h2;

import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * H2's DDL. It takes no second {@code ADD COLUMN} in one statement; several columns go in one list in parentheses. A DDL statement commits the open transaction
 * ("This command commits an open transaction in this connection"). An unquoted name is stored in upper case unless the database is set otherwise.
 *
 * <p>ALTER TABLE: <a href="https://h2database.com/html/commands.html#alter_table_add">ADD</a>,
 * <a href="https://h2database.com/html/commands.html#alter_table_drop_column">DROP COLUMN</a>,
 * <a href="https://h2database.com/html/commands.html#alter_table_alter_column">ALTER COLUMN ... RESTART WITH</a>. Catalog:
 * <a href="https://h2database.com/html/systemtables.html#information_schema_check_constraints">CHECK_CONSTRAINTS</a>.
 */
public final class H2Ddl implements DdlSyntax {
    public static final H2Ddl INSTANCE = new H2Ddl();

    private H2Ddl() {
    }

    @Override
    public List<String> addColumns(@Untainted String table, List<Column> columns) {
        if (columns.size() == 1) {
            return DdlSyntax.super.addColumns(table, columns);
        }
        StringJoiner added = new StringJoiner(", ", "ALTER TABLE " + table + " ADD (", ")");
        for (Column column : columns) {
            added.add(column.name() + " " + column.definition());
        }
        return List.of(added.toString());
    }

    @Override
    public @Untainted String schemaExistsQuery(@Untainted String schema) {
        return "SELECT 1 FROM information_schema.schemata WHERE UPPER(schema_name) = UPPER('" + schema + "')";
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
        return Optional.of("ALTER TABLE " + table + " ALTER COLUMN " + column + " RESTART WITH " + next);
    }
}
