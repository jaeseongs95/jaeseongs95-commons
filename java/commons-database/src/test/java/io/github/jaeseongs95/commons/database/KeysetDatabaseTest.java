// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** Pages of {@link KeysetOrder} walked forwards and backwards on the database of the run, over rows that share their sort time and rows that have none. */
@DatabaseTest
@VeridgerKind("INT")
class KeysetDatabaseTest {
    private static final String TABLE = "keyset_item";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final int PAGE = 2;
    private static final LocalDateTime EARLY = LocalDateTime.of(2026, 12, 1, 8, 0);

    private record Item(String id, @Nullable LocalDateTime madeAt) {
    }

    private DatabaseProduct product;
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void rows(DatabaseLease lease) throws SQLException {
        product = lease.product();
        connection = TestSql.connect(lease.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + product.columnTypes().varcharType(8) + " NOT NULL PRIMARY KEY, made_at " + product.columnTypes().timestampType()
                + ")").update();
        for (String[] row : new String[][] {{"a", "1"}, {"b", "2"}, {"c", "2"}, {"d", "2"}, {"e", "2"}, {"f", "2"}, {"g", "3"}}) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, made_at) VALUES (?, ?)").params(row[0], EARLY.plusHours(Long.parseLong(row[1]))).update();
        }
        for (String id : new String[] {"n1", "n2", "n3", "n4", "n5"}) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (?)").params(id).update();
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private List<Item> read(KeysetOrder order, @Untainted String filter, @Nullable KeysetSeek seek, boolean limited) {
        @Untainted String select = "SELECT id, made_at FROM " + QUALIFIED + filter + order.page(seek);
        JdbcClient.StatementSpec statement = jdbc.sql(limited ? product.dialect().applyLimit(select, "3") : select);
        if (seek != null) {
            statement = statement.param("dateAfterId", seek.id());
            if (seek.at() != null) {
                statement = statement.param("dateAfter", LocalDateTime.ofInstant(seek.at(), ZoneOffset.UTC));
            }
        }
        return statement.query(Item.class).stream().map(Objects::<Item>requireNonNull).toList();
    }

    private static List<Item> page(List<Item> readAhead) {
        return readAhead.subList(0, Math.min(PAGE, readAhead.size()));
    }

    private static KeysetSeek next(Item row, KeysetSeek.Direction direction) {
        return new KeysetSeek(row.madeAt() == null ? null : row.madeAt().toInstant(ZoneOffset.UTC), row.id(), direction);
    }

    // TODO-CASE pages walked forwards give every row once in list order, and the page before each page's first row is the page before it, also across equal and missing times
    @ParameterizedTest
    @CsvSource({"true, true, true", "false, true, false", "true, false, true", "false, false, false",
            "true, true, false", "false, true, true", "true, false, false", "false, false, true"})
    void pagesForwardsAndBackwardsGiveTheSameRows(boolean ascending, boolean nullableTime, boolean idAscending) {
        KeysetOrder order = new KeysetOrder("made_at", "id", ascending, nullableTime, idAscending);
        @Untainted String filter = nullableTime ? " WHERE 1 = 1" : " WHERE made_at IS NOT NULL";
        List<Item> all = read(order, filter, null, false);

        Comparator<LocalDateTime> times = ascending ? Comparator.naturalOrder() : Comparator.reverseOrder();
        Comparator<String> ids = idAscending ? Comparator.naturalOrder() : Comparator.reverseOrder();
        List<Item> expected = new ArrayList<>(all);
        expected.sort(Comparator.comparing(Item::madeAt, Comparator.nullsLast(times)).thenComparing(Item::id, ids));
        assertEquals(expected, all);
        assertEquals(nullableTime ? 12 : 7, all.size());

        List<List<Item>> pages = new ArrayList<>();
        KeysetSeek seek = null;
        while (true) {
            List<Item> readAhead = read(order, filter, seek, true);
            pages.add(page(readAhead));
            if (readAhead.size() <= PAGE) {
                break;
            }
            seek = next(page(readAhead).getLast(), KeysetSeek.Direction.AFTER);
        }
        assertEquals(all, pages.stream().flatMap(List::stream).toList());

        for (int i = pages.size() - 1; i > 0; i--) {
            KeysetSeek back = next(pages.get(i).getFirst(), KeysetSeek.Direction.BEFORE);
            List<Item> readAhead = read(order, filter, back, true);
            assertEquals(pages.get(i - 1), back.inListOrder(page(readAhead)), "the page before page " + i);
            assertEquals(i > 1, readAhead.size() > PAGE, "more rows before page " + (i - 1));
        }
        assertEquals(List.of(), read(order, filter, next(all.getFirst(), KeysetSeek.Direction.BEFORE), true));
    }
}
