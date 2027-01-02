// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.relational.core.dialect.LimitClause;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** The row limits, offsets, parts of a time and text functions the dialect spells, answered by the database of the run. */
@DatabaseTest
@VeridgerKind("INT")
class RowSelectionDatabaseTest {
    private static final String TABLE = "row_selection";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;

    private DatabaseProduct product;
    private ConnectedDialect database;
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void fiveRows(DatabaseLease lease) throws SQLException {
        product = lease.product();
        ColumnTypes types = product.columnTypes();
        database = new ConnectedDialect(lease.owner());
        connection = TestSql.connect(lease.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, word " + types.varcharType(16) + ", korean " + types.varcharType(16)
                + ", made_at " + types.timestampType() + ")").update();
        for (long id = 1; id <= 5; id++) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, word, korean, made_at) VALUES (?, 'abcdef', ?, ?)").params(id, "한글", LocalDateTime.of(2026, 12, 31, 23, 59, 58))
                    .update();
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private List<Long> ids(String sql, Object... params) {
        return jdbc.sql(java.util.Objects.requireNonNull(sql)).params(params).query(Long.class).stream().map(Objects::<Long>requireNonNull).toList();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0090")
    void theRowLimitAsAParameterAndAsDigitsReadsTheFirstRows() {
        SqlDialect dialect = database.dialect();
        String ordered = "SELECT id FROM " + QUALIFIED + " ORDER BY id ";
        assertEquals(List.of(1L, 2L), ids(ordered + dialect.rowLimit("?"), 2));
        assertEquals(List.of(1L, 2L, 3L), ids(ordered + dialect.rowLimit("3")));
        assertEquals(List.of(1L, 2L), ids(database.query("SELECT id FROM " + QUALIFIED).orderBy("id").limit("?"), 2));
        String limited = database.limitedSubquery("SELECT COUNT(*) FROM (", "SELECT id FROM " + QUALIFIED + " ORDER BY id", ") limited");
        assertEquals(List.of(2L), ids(limited, 2));
    }

    // TODO-CASE a limit of any rows runs on a query without ORDER BY on every product, and the statistics statement of a product that has one runs in a transaction
    @Test
    void aLimitOfAnyRowsNeedsNoOrderAndTheStatisticsCanBeRefreshed() throws SQLException {
        String any = database.limitedSubquery("SELECT COUNT(*) FROM (", "SELECT id FROM " + QUALIFIED, ") limited");
        assertEquals(List.of(2L), ids(any, 2));
        assertEquals(List.of(5L), ids(any, 9));

        connection.setAutoCommit(false);
        product.dialect().statisticsRefresh(QUALIFIED).ifPresent(sql -> jdbc.sql(sql).update());
        assertEquals(List.of(5L), ids("SELECT COUNT(*) FROM " + QUALIFIED));
        connection.commit();
        connection.setAutoCommit(true);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0091")
    void theOffsetsSkipRowsAlikeInHandWrittenAndDerivedQueries() {
        SqlDialect dialect = database.dialect();
        LimitClause derived = dialect.limit();
        String ordered = "SELECT id FROM " + QUALIFIED + " ORDER BY id ";
        assertEquals(List.of(4L, 5L), ids(ordered + dialect.rowOffset("3")));
        assertEquals(List.of(2L, 3L), ids(ordered + dialect.rowLimitOffset("2", "1")));
        assertEquals(List.of(1L, 2L), ids(ordered + derived.getLimit(2)));
        assertEquals(List.of(4L, 5L), ids(ordered + derived.getOffset(3)));
        assertEquals(List.of(2L, 3L), ids(ordered + derived.getLimitOffset(2, 1)));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0092")
    void thePartsOfAStoredTimeAreTheFieldsThatWereWritten() {
        List<Integer> parts = java.util.Arrays.stream(SqlDialect.TimeField.values())
                .map(field -> jdbc.sql("SELECT " + database.timeField(field, "made_at") + " FROM " + QUALIFIED + " WHERE id = 1").query(Integer.class).single())
                .toList();
        assertEquals(List.of(2026, 12, 31, 23, 59), parts);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0093")
    void theTextFunctionsOfOldScriptsCountAsTheAnsiOnesDo() {
        DdlSyntax ddl = product.ddl();
        String from = " FROM " + QUALIFIED + " WHERE id = 1";
        assertEquals("bcd", jdbc.sql("SELECT " + ddl.substring("word", "2", "3") + from).query(String.class).single());
        assertEquals(3, jdbc.sql("SELECT " + ddl.position("'cd'", "word") + from).query(Integer.class).single());
        assertEquals(6, jdbc.sql("SELECT " + ddl.octetLength("korean") + from).query(Integer.class).single(), "two Korean syllables are six bytes of UTF-8");
    }
}
