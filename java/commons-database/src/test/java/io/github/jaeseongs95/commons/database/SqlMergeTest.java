// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.content.StoredValues;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** The statements that stand for {@code ON CONFLICT} and {@code MERGE}, on a table with a key of three columns, made for each test on the database of the run and dropped after it. */
@DatabaseTest
@VeridgerKind("INT")
class SqlMergeTest {
    private static final String TABLE = "sql_merge_receipt";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 3, 4, 5, 6, 7);
    private static final Row OTHER = new Row("other", "o".repeat(64), "other", FIRST);

    private record Row(String operationKey, String requestDigest, @Nullable String response, LocalDateTime createdAt) {
    }

    private Connection connection;
    private DatabaseProduct product;
    private JdbcClient jdbc;
    private JdbcTemplate template;
    private TransactionTemplate transaction;

    private int upsert(SqlMerge merge, UnaryOperator<@Nullable Object[]> bind) {
        return Objects.requireNonNull(transaction.execute(_ -> merge.upsert(template, bind)));
    }

    private boolean insertIfAbsent(SqlMerge merge) {
        return Objects.requireNonNull(transaction.execute(_ -> merge.insertIfAbsent(template, UnaryOperator.identity())));
    }

    @BeforeEach
    void anotherRowOfTheSameToolAndScope(DatabaseLease database) throws SQLException {
        product = database.product();
        connection = TestSql.connect(database.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
        ColumnTypes types = product.columnTypes();
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (tool " + types.varcharType(64) + " NOT NULL, scope " + types.varcharType(128) + " NOT NULL, operation_key " + types.varcharType(128)
                + " NOT NULL, request_digest " + types.varcharType(64) + " NOT NULL, response " + types.clobType() + ", created_at " + types.timestampType()
                + " NOT NULL, PRIMARY KEY (tool, scope, operation_key))").update();
        connection.setAutoCommit(false);
        DataSource dataSource = new SingleConnectionDataSource(connection, true);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        template = new JdbcTemplate(dataSource);
        upsert(merge(OTHER), UnaryOperator.identity());
    }

    @AfterEach
    void close() throws SQLException {
        try (Connection closed = connection) {
            if (!closed.getAutoCommit()) {
                closed.rollback();
                closed.setAutoCommit(true);
            }
            TestTables.drop(closed, TABLE);
        }
    }

    private SqlMerge key(String key) {
        return SqlMerge.into(product, QUALIFIED).key("tool", "t").key("scope", "s").key("operation_key", key);
    }

    private SqlMerge merge(Row row) {
        return key(row.operationKey()).set("request_digest", row.requestDigest()).set("response", row.response()).insertOnly("created_at", row.createdAt());
    }

    private static Row row(String digest, @Nullable String response, LocalDateTime createdAt) {
        return new Row("key", digest.repeat(64), response, createdAt);
    }

    private List<Row> rows() {
        return jdbc.sql("SELECT operation_key, request_digest, response, created_at FROM " + QUALIFIED + " WHERE tool = 't' ORDER BY operation_key").query(Row.class).stream().map(Objects::<Row>requireNonNull).toList();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0001")
    void anUpsertInsertsTheMissingRowAndThenUpdatesOnlyThatRowAndNotWhatIsForTheInsertAlone() {
        assertEquals(1, upsert(merge(row("a", "first", FIRST)), UnaryOperator.identity()));
        assertEquals(List.of(row("a", "first", FIRST), OTHER), rows());
        assertEquals(1, upsert(merge(row("b", "second", FIRST.plusDays(1))), UnaryOperator.identity()));
        assertEquals(List.of(row("b", "second", FIRST), OTHER), rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0094")
    void anIdempotentReUpsertWithSameValuesAndStoredValuesBindSucceeds() {
        Row same = row("a", null, FIRST);
        assertEquals(1, upsert(merge(same), StoredValues::bind));
        assertEquals(List.of(same, OTHER), rows());
        // Re-upserting the exact same values must not be mistaken for a missing row.
        upsert(merge(same), StoredValues::bind);
        assertEquals(List.of(same, OTHER), rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0095")
    void anInsertIfAbsentLeavesTheRowThatIsThere() {
        assertTrue(insertIfAbsent(merge(row("a", "first", FIRST))));
        assertFalse(insertIfAbsent(merge(row("b", "second", FIRST.plusDays(1)))));
        assertEquals(List.of(row("a", "first", FIRST), OTHER), rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0096")
    void anUpsertWithNothingToUpdateLeavesTheRowThatIsThere() {
        assertEquals(0, upsert(key("other").insertOnly("created_at", FIRST.plusDays(1)), UnaryOperator.identity()));
        assertEquals(List.of(OTHER), rows());
    }

    // TODO-CASE a batch insert answers each row in order, skips taken keys, and the transaction reads and writes on after a skip
    @Test
    void aBatchInsertAnswersEachRowAndTheTransactionGoesOnAfterASkip() {
        Row added = new Row("added", "a".repeat(64), "added", FIRST);
        Row again = new Row("added", "b".repeat(64), "again", FIRST);
        Row taken = new Row("other", "c".repeat(64), "taken", FIRST);
        Row last = new Row("zz", "d".repeat(64), "last", FIRST);

        List<Row> seen = transaction.execute(_ -> {
            assertEquals(List.of(SqlMerge.RowOutcome.SKIPPED, SqlMerge.RowOutcome.WRITTEN, SqlMerge.RowOutcome.SKIPPED),
                    SqlMerge.insertAllIfAbsent(template, List.of(merge(taken), merge(added), merge(again)), UnaryOperator.identity()));
            assertFalse(merge(taken).insertIfAbsent(template, UnaryOperator.identity()));
            assertTrue(merge(last).insertIfAbsent(template, UnaryOperator.identity()), "a write after the skip, in the same transaction");
            return rows();
        });

        assertEquals(List.of(added, OTHER, last), seen);
        assertEquals(List.of(added, OTHER, last), rows());
    }

    // TODO-CASE a write fails with what the exception translator of the caller's template makes of the failure
    @Test
    void aFailureIsTranslatedByTheTranslatorOfTheCallersTemplate() {
        template.setExceptionTranslator((_, _, failure) -> new Translated(failure));
        SqlMerge withoutTime = key("a").set("request_digest", "a");

        assertThrows(Translated.class, () -> upsert(withoutTime, UnaryOperator.identity()));
        assertThrows(Translated.class, () -> insertIfAbsent(withoutTime));
    }

    private static final class Translated extends DataAccessException {
        @Serial
        private static final long serialVersionUID = 1L;

        Translated(Throwable cause) {
            super("translated by the caller", cause);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0017")
    void aWriteOutsideATransactionIsRefused() {
        assertThrows(IllegalStateException.class, () -> merge(row("a", "first", FIRST)).upsert(template, UnaryOperator.identity()));
        assertThrows(IllegalStateException.class, () -> merge(row("a", "first", FIRST)).insertIfAbsent(template, UnaryOperator.identity()));
        assertThrows(IllegalStateException.class, () -> SqlMerge.insertAllIfAbsent(template, List.of(merge(row("a", "first", FIRST))), UnaryOperator.identity()));
        assertEquals(List.of(OTHER), rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0018")
    void anIncrementColumnCountsTheWritesOfTheRow() throws SQLException {
        String counted = TestTables.SCHEMA + ".sql_merge_counted";
        TestTables.drop(connection, "sql_merge_counted");
        String text = product.columnTypes().varcharType(32);
        jdbc.sql("CREATE TABLE " + counted + " (name " + text + " NOT NULL PRIMARY KEY, writes INTEGER NOT NULL)").update();
        try {
            SqlMerge merge = SqlMerge.into(product, counted).key("name", "n").increment("writes", 5);
            for (int expected = 5; expected <= 7; expected++) {
                assertEquals(1, upsert(merge, UnaryOperator.identity()));
                assertEquals(expected, jdbc.sql("SELECT writes FROM " + counted).query(Integer.class).single());
            }
        } finally {
            TestTables.drop(connection, "sql_merge_counted");
            connection.commit();
        }
    }
}
