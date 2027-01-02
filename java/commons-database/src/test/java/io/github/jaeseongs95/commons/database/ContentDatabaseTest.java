// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.json.JsonMapper;

import io.github.jaeseongs95.commons.crypto.SecretSealer;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.Encrypted;
import io.github.jaeseongs95.commons.database.content.EncryptedRecords;
import io.github.jaeseongs95.commons.database.content.JsonRecords;
import io.github.jaeseongs95.commons.database.content.StoredValues;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.ReversedContent;
import io.github.jaeseongs95.commons.test.database.TestSealer;

/** The columns of the {@code content} package through a real table: sealed values, encoded content, JSON documents and the bound parameters of {@link StoredValues}. */
@DatabaseTest
@VeridgerKind("INT")
public class ContentDatabaseTest {
    private static final String TABLE = "content_round_trip";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final LocalDateTime AT = LocalDateTime.of(2026, 3, 4, 5, 6, 7, 89_000_000);

    public record Credential(String id, String fingerprint, @Encrypted(scope = "test.credential", name = "id", bind = "fingerprint") @Nullable String token, LocalDateTime createdAt) {
    }

    private enum State {
        OPEN, CLOSED;

        @Override
        public String toString() {
            return "label:" + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private ColumnTypes types;
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void connect(DatabaseLease database) throws SQLException {
        types = database.product().columnTypes();
        connection = TestSql.connect(database.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0076")
    void aSealedComponentIsStoredSealedAndOpensFromTheRowThatWasRead() {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.varcharType(36) + " NOT NULL PRIMARY KEY, fingerprint " + types.varcharType(64) + " NOT NULL, token "
                + types.clobType() + ", created_at " + types.timestampType() + " NOT NULL)").update();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("sealer", new TestSealer());
        EncryptedRecords records = new EncryptedRecords(beans.getBeanProvider(SecretSealer.class));
        List<Credential> written = List.of(new Credential("a", "fp1", "비밀 😀 ".repeat(3_000), AT), new Credential("b", "fp2", null, AT), new Credential("c", "fp3", "", AT));
        for (Credential credential : written) {
            Map<String, @Nullable Object> columns = records.columns(credential);
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, fingerprint, token, created_at) VALUES (?, ?, ?, ?)")
                    .param(columns.get("id")).param(columns.get("fingerprint")).param(columns.get("token")).param(columns.get("created_at")).update();
        }

        List<Credential> stored = jdbc.sql("SELECT id, fingerprint, token, created_at FROM " + QUALIFIED + " ORDER BY id").query(Credential.class).stream().map(Objects::<Credential>requireNonNull).toList();

        assertFalse(Objects.requireNonNull(stored.getFirst().token()).contains("비밀"), "the column holds no plain text");
        assertNull(stored.get(1).token());
        assertEquals(written, stored.stream().map(row -> records.open(row, Credential.class)).toList(), "a sealed empty text opens as the empty text");
    }

    @Test
    @VeridgerCase("CF-TC-INT-0077")
    void encodedContentAndARewrittenJsonDocumentKeepTheirText() {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY, content " + types.clobType() + ", document " + types.clobType() + ")").update();
        ContentColumnCodec codec = new ReversedContent();
        String content = "내용 😀 " + "x".repeat(40_000);
        String document = "{\"title\":\"제목 😀\",\"price\":1.50,\"state\":\"OPEN\"}";
        JsonRecords documents = new JsonRecords(JsonMapper.builder().build());
        String encoded = codec.encode(content);
        assertNotNull(encoded);
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, content, document) VALUES (1, ?, ?)").params(encoded, document).update();

        String read = jdbc.sql("SELECT document FROM " + QUALIFIED + " WHERE id = 1").query(String.class).single();
        jdbc.sql("UPDATE " + QUALIFIED + " SET document = ? WHERE id = 1").param(documents.withEnum(read, "state", State.CLOSED)).update();

        assertEquals(content, codec.decode(jdbc.sql("SELECT content FROM " + QUALIFIED + " WHERE id = 1").query(String.class).single()));
        assertEquals("{\"title\":\"제목 😀\",\"price\":1.50,\"state\":\"CLOSED\"}", jdbc.sql("SELECT document FROM " + QUALIFIED + " WHERE id = 1").query(String.class).single());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0078")
    void theParametersStoredValuesBindsAreTakenByTheDatabase() {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (state " + types.varcharType(16) + ", reference CHAR(36), happened_at " + types.timestampType() + ", missing "
                + types.varcharType(16) + ")").update();
        UUID reference = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        Instant happened = Instant.parse("2026-03-04T05:06:07.089Z");

        jdbc.sql("INSERT INTO " + QUALIFIED + " (state, reference, happened_at, missing) VALUES (?, ?, ?, ?)")
                .params(Arrays.asList(StoredValues.bind(State.CLOSED, reference, happened, null))).update();

        assertEquals(List.of("CLOSED", reference.toString(), "2026-03-04T05:06:07.089Z"), jdbc.sql("SELECT state, reference, happened_at FROM " + QUALIFIED + " WHERE missing IS NULL")
                .query((row, _) -> List.of(row.getString(1), row.getString(2), StoredValues.isoOrNull(row.getObject(3, LocalDateTime.class)))).single());
    }
}
