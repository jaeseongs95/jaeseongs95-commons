// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** An empty text is stored as NULL, the one meaning of "no value", whichever way of Spring binds it. */
class EmptyTextAsNullDataSourceTest {
    private final SingleConnectionDataSource database = new SingleConnectionDataSource("jdbc:h2:mem:" + UUID.randomUUID(), true);
    private final JdbcTemplate template = new JdbcTemplate(new EmptyTextAsNullDataSource(database));
    private final JdbcClient client = JdbcClient.create(template);

    @BeforeEach
    void createTheTable() {
        template.execute("CREATE TABLE note (id INTEGER PRIMARY KEY, body VARCHAR(20))");
    }

    @AfterEach
    void closeTheDatabase() {
        database.destroy();
    }

    @Test
    void anEmptyTextBoundByNameByPositionOrInABatchIsStoredAsNull() {
        client.sql("INSERT INTO note (id, body) VALUES (1, :body)").param("body", "").update();
        client.sql("INSERT INTO note (id, body) VALUES (2, ?)").param("").update();
        template.update("INSERT INTO note (id, body) VALUES (3, ?)", "");
        template.batchUpdate("INSERT INTO note (id, body) VALUES (?, ?)", List.of(new Object[] {4, ""}, new Object[] {5, "kept"}));

        assertEquals(List.of(1, 2, 3, 4), client.sql("SELECT id FROM note WHERE body IS NULL ORDER BY id").query(Integer.class).list());
        assertEquals("kept", client.sql("SELECT body FROM note WHERE id = 5").query(String.class).single());
    }

    @Test
    void aTextOfOneBlankIsAValueAndStaysOne() {
        client.sql("INSERT INTO note (id, body) VALUES (1, ?)").param(" ").update();

        assertEquals(" ", client.sql("SELECT body FROM note WHERE id = 1").query(String.class).single());
    }
}
