// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** The empty text on the database of the run: NULL through the pool's data source, and told apart from blanks by {@link DdlSyntax#emptyText} where it is stored. */
@DatabaseTest
@VeridgerKind("INT")
class EmptyTextDatabaseTest {
    private static final String TABLE = "empty_text";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final String INSERT = "INSERT INTO " + QUALIFIED + " (id, short_text, long_text) VALUES (?, ?, ?)";

    private DatabaseLease lease;
    private ColumnTypes types;
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void makeTable(DatabaseLease database) throws SQLException {
        lease = database;
        types = database.product().columnTypes();
        connection = TestSql.connect(database.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY, short_text " + types.varcharType(16) + ", long_text " + types.clobType() + ")").update();
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private List<List<@Nullable String>> rows() {
        return jdbc.sql("SELECT short_text, long_text FROM " + QUALIFIED + " ORDER BY id").query((row, _) -> {
            List<@Nullable String> values = new ArrayList<>();
            values.add(row.getString(1));
            values.add(row.getString(2));
            return values;
        }).list();
    }

    private static List<@Nullable String> both(@Nullable String value) {
        List<@Nullable String> values = new ArrayList<>();
        values.add(value);
        values.add(value);
        return values;
    }

    @Test
    @VeridgerCase("CF-TC-INT-0085")
    void thePoolWritesAnEmptyTextAsNullByPositionByNameAndInABatchAndKeepsBlanks() {
        jdbc.sql(INSERT).params(1, "", "").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, short_text, long_text) VALUES (:id, :value, :value)").params(Map.of("id", 2, "value", "")).update();
        TestSql.template(lease.owner()).batchUpdate(INSERT, List.of(new Object[] {3, "", ""}, new Object[] {4, " ", " "}));

        assertEquals(List.of(both(null), both(null), both(null), both(" ")), rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0086")
    void anEmptyTextIsNoValueForARequiredColumn() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY, required " + types.varcharType(16) + " NOT NULL)").update();

        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> jdbc.sql("INSERT INTO " + QUALIFIED + " (id, required) VALUES (?, ?)").params(1, "").update());
    }

    /** Written without the pool's layer: an empty text the database holds (on Oracle as NULL) is the empty one, and a text of blanks is not. */
    @Test
    @VeridgerCase("CF-TC-INT-0087")
    void theEmptyTextConditionMatchesAnEmptyTextAndNotABlankOne() throws SQLException {
        try (Connection raw = lease.dataSources().direct(lease.config(1)).getConnection()) {
            JdbcClient unwrapped = TestTables.jdbc(raw);
            unwrapped.sql(INSERT).params(1, "", "").update();
            unwrapped.sql(INSERT).params(2, "  ", "  ").update();
            unwrapped.sql(INSERT).params(3, "a", "a").update();
        }
        DdlSyntax ddl = lease.product().ddl();
        assertEquals(List.of(1), matching(ddl.emptyText("short_text")), "short_text");
        assertEquals(List.of(1), matching(ddl.emptyText("long_text")), "long_text");
    }

    private List<Integer> matching(@Untainted String condition) {
        return jdbc.sql("SELECT id FROM " + QUALIFIED + " WHERE " + condition).query(Integer.class).stream().map(Objects::<Integer>requireNonNull).toList();
    }
}
