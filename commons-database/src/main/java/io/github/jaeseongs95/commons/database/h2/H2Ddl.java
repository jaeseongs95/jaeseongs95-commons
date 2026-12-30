// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.h2;

import java.util.List;
import java.util.Optional;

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
    /** Singleton instance for H2 DDL syntax. */
    public static final H2Ddl INSTANCE = new H2Ddl();

    private H2Ddl() {
    }

    @Override
    public List<@Untainted String> addColumns(@Untainted String table, List<Column> columns) {
        if (columns.isEmpty()) {
            return List.of();
        }
        if (columns.size() == 1) {
            return DdlSyntax.super.addColumns(table, columns);
        }
        StringBuilder added = new StringBuilder("ALTER TABLE ").append(table).append(" ADD (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                added.append(", ");
            }
            Column column = columns.get(i);
            added.append(column.name()).append(' ').append(column.definition());
        }
        added.append(')');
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
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
        return Optional.of(new StringBuilder("ALTER TABLE ").append(table).append(" ALTER COLUMN ").append(column).append(" RESTART WITH ").append(next).toString());
    }
}
