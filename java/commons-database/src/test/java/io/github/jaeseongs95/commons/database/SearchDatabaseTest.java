// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** {@link LikePattern} and {@link KeywordSearch} run on the database of the run: every character of a keyword is literal. */
@DatabaseTest
@VeridgerKind("INT")
class SearchDatabaseTest {
    private static final String TABLE = "keyword_item";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;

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
        String text = product.columnTypes().varcharType(32);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY, title " + text + " NOT NULL, note " + text + " NOT NULL)").update();
        List<String> titles = List.of("50% done", "50 done", "a_b", "axb", "wow!", "wow", "C:\\temp", "C:temp", "[x] list", "x list");
        for (int i = 0; i < titles.size(); i++) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, title, note) VALUES (?, ?, ?)").params(i, titles.get(i), i < 2 ? "Release" : "other").update();
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private List<Integer> matching(String pattern) {
        return jdbc.sql("SELECT id FROM " + QUALIFIED + " WHERE title LIKE :pattern " + LikePattern.ESCAPE_CLAUSE + " ORDER BY id").param("pattern", pattern)
                .query(Integer.class).stream().map(Objects::<Integer>requireNonNull).toList();
    }

    // TODO-CASE a keyword with %, _, !, a backslash or a bracket finds only the rows that hold it, on every product
    @Test
    void everyCharacterOfAKeywordIsLiteral() {
        assertEquals(List.of(0), matching(LikePattern.contains(product, "0%")));
        assertEquals(List.of(2), matching(LikePattern.contains(product, "a_b")));
        assertEquals(List.of(4), matching(LikePattern.endsWith(product, "w!")));
        assertEquals(List.of(6), matching(LikePattern.startsWith(product, "C:\\")));
        assertEquals(List.of(8), matching(LikePattern.contains(product, "[x]")));
    }

    private List<Integer> found(KeywordSearch.Match match, String... keywords) {
        KeywordSearch.Condition condition = new KeywordSearch(List.of("title", "note"), match).condition(product, List.of(keywords));
        return jdbc.sql("SELECT id FROM " + QUALIFIED + " WHERE " + condition.sql() + " ORDER BY id").params(condition.parameters()).query(Integer.class).stream().map(Objects::<Integer>requireNonNull).toList();
    }

    // TODO-CASE a keyword search ignores case across columns and takes any or all of the keywords
    @Test
    void findsAnyOrAllKeywordsInAnyColumn() {
        assertEquals(List.of(0, 1, 4, 5), found(KeywordSearch.Match.ANY, "RELEASE", "wow"));
        assertEquals(List.of(0), found(KeywordSearch.Match.ALL, "release", "50%"));
        assertEquals(List.of(), found(KeywordSearch.Match.ALL, "release", "wow"));
    }
}
