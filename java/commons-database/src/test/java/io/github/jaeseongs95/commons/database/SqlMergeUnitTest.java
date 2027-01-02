// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static io.github.jaeseongs95.commons.database.Nulls.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Unit boundary tests for {@link SqlMerge}: null/blank validation, missing keys/values, and nullable {@code set}/{@code insertOnly} values. */
@VeridgerKind("UNIT")
class SqlMergeUnitTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0803")
    void rejectsNullOrBlankIdentifiersAndNullKeyValue() {
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "  "));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key(nullValue(), "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key(" ", "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", null));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").set(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").set("", "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").insertOnly(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").insertOnly(" ", "v"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0804")
    void requiresKeysAndUpdateValueColumns() {
        SqlMerge noKeys = SqlMerge.into(DatabaseProduct.H2, "app.t").set("v", 1);
        assertThrows(IllegalStateException.class, noKeys::insertSql);
        assertThrows(IllegalStateException.class, noKeys::insertParams);
        assertThrows(IllegalStateException.class, noKeys::updateSql);
        assertThrows(IllegalStateException.class, noKeys::updateParams);

        SqlMerge keyOnly = SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", 1);
        assertEquals("INSERT INTO app.t (id) VALUES (?)", keyOnly.insertSql());
        assertArrayEquals(new Object[] {1}, keyOnly.insertParams());
        assertThrows(IllegalStateException.class, keyOnly::updateSql);
        assertThrows(IllegalStateException.class, keyOnly::updateParams);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0273")
    void rejectsNamesThatAreNotIdentifiersAndColumnsNamedTwice() {
        for (String table : new String[] {"a.b.c", "t; DROP TABLE x", "t --", "\"T\"", "1t"}) {
            assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, table), table);
        }
        SqlMerge merge = SqlMerge.into(DatabaseProduct.H2, "t").key("id", 1);
        for (String column : new String[] {"a.b", "kind code", ":next_no", "next_no\"", "1next"}) {
            assertThrows(IllegalArgumentException.class, () -> merge.set(column, 1), column);
        }
        assertThrows(IllegalArgumentException.class, () -> merge.set("ID", 1));
        assertThrows(IllegalArgumentException.class, () -> merge.increment("id", 1));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0274")
    void onlyPostgresHasOneStatementForTheWrite() {
        List<String> columns = List.of("id", "note", "writes");
        assertEquals(Optional.of("INSERT INTO app.t AS merged (id, note, writes) VALUES (?, ?, ?) ON CONFLICT (id) DO UPDATE SET note = EXCLUDED.note, writes = merged.writes + 1"),
                DatabaseProduct.POSTGRESQL.dialect().insertOnConflict("app.t", columns, List.of("id"), List.of("note"), List.of("writes")));
        assertEquals(Optional.of("INSERT INTO app.t AS merged (id, note, writes) VALUES (?, ?, ?) ON CONFLICT (id) DO NOTHING"),
                DatabaseProduct.POSTGRESQL.dialect().insertOnConflict("app.t", columns, List.of("id"), List.of(), List.of()));
        for (DatabaseProduct product : DatabaseProduct.values()) {
            if (product != DatabaseProduct.POSTGRESQL) {
                assertEquals(Optional.empty(), product.dialect().insertOnConflict("t", columns, List.of("id"), List.of(), List.of()), product.name());
            }
        }
    }

    // TODO-CASE a batch insert of rows that differ in table or columns is refused before anything is sent, and no rows are no work
    @Test
    void aBatchTakesRowsOfOneShapeOnly() {
        JdbcTemplate template = new JdbcTemplate();
        SqlMerge first = SqlMerge.into(DatabaseProduct.POSTGRESQL, "app.t").key("id", 1).set("v", 1);
        for (SqlMerge other : List.of(SqlMerge.into(DatabaseProduct.POSTGRESQL, "app.u").key("id", 1).set("v", 1),
                SqlMerge.into(DatabaseProduct.POSTGRESQL, "app.t").key("id", 1).set("w", 1),
                SqlMerge.into(DatabaseProduct.POSTGRESQL, "app.t").key("id", 1).insertOnly("v", 1),
                SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", 1).set("v", 1))) {
            assertThrows(IllegalArgumentException.class, () -> SqlMerge.insertAllIfAbsent(template, List.of(first, other), UnaryOperator.identity()));
        }
        assertEquals(List.of(), SqlMerge.insertAllIfAbsent(template, List.of(), UnaryOperator.identity()));
    }

    // TODO-CASE a driver that gives no row count for a batch leaves that row's outcome unknown
    @Test
    void aRowWithoutACountIsUnknown() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        JdbcTemplate template = new JdbcTemplate(dataSource) {
            @Override
            public int[] batchUpdate(String sql, List<? extends @Nullable Object[]> batchArgs) {
                return new int[] {1, 0, Statement.SUCCESS_NO_INFO};
            }
        };
        List<SqlMerge> rows = IntStream.range(0, 3).mapToObj(id -> SqlMerge.into(DatabaseProduct.POSTGRESQL, "app.t").key("id", id)).toList();

        List<SqlMerge.RowOutcome> outcomes = new TransactionTemplate(new DataSourceTransactionManager(dataSource))
                .execute(_ -> SqlMerge.insertAllIfAbsent(template, rows, UnaryOperator.identity()));

        assertEquals(List.of(SqlMerge.RowOutcome.WRITTEN, SqlMerge.RowOutcome.SKIPPED, SqlMerge.RowOutcome.UNKNOWN), outcomes);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0805")
    void acceptsNullableValuesInSetAndInsertOnly() {
        SqlMerge merge = SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", "k1").set("note", null).insertOnly("extra", null);
        assertEquals("UPDATE app.t SET note = ? WHERE id = ?", merge.updateSql());
        assertArrayEquals(new @Nullable Object[] {null, "k1"}, merge.updateParams());
        assertEquals("INSERT INTO app.t (id, note, extra) VALUES (?, ?, ?)", merge.insertSql());
        assertArrayEquals(new @Nullable Object[] {"k1", null, null}, merge.insertParams());
    }
}
