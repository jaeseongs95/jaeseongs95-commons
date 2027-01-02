// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.DisabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.Overlap;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** A key is used once in its scope, also by two transactions at once, on a table whose names are the application's. */
@DatabaseTest
@VeridgerKind("INT")
class UsedKeysDatabaseTest {
    private static final String H2_DUPLICATE_KEY = "H2 retries a duplicate of an uncommitted key of a unique index without waiting on its transaction, so the wait cannot be observed";
    private static final Instant NOW = Instant.parse("2026-03-08T02:30:00Z");
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(120);

    private final @Untainted String table = "used_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private DatabaseLease lease;
    private UsedKeys keys;

    @BeforeEach
    void makeTable(DatabaseLease database) throws SQLException {
        lease = database;
        String text = database.product().columnTypes().varcharType(64);
        String time = database.product().columnTypes().timestampType();
        try (Connection connection = TestSql.connect(database.owner()); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (issuer " + text + " NOT NULL, token " + text + " NOT NULL, ends_at " + time + " NOT NULL, made_at " + time
                    + " NOT NULL, PRIMARY KEY (issuer, token))");
        }
        JdbcTemplate template = new JdbcTemplate(database.owner());
        template.setExceptionTranslator(SqlErrors.translator(database.owner()));
        keys = new UsedKeys(JdbcClient.create(template), template, new ConnectedDialect(database.owner()), new UtcTimestampColumns(new Timestamps(ChronoUnit.MILLIS)),
                new UsedKeys.Table(table, "issuer", "token", "ends_at", "made_at"));
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner()); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE " + table);
        }
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(new DatabaseTransactionManager(lease.owner())).execute(_ -> work.get());
    }

    private boolean consume(String scope, String key, Instant expiresAt) {
        return inTransaction(() -> keys.consume(scope, key, expiresAt, NOW));
    }

    private List<String> tokens() {
        return TestSql.client(lease.owner()).sql("SELECT token FROM " + table + " ORDER BY token").query((row, _) -> Objects.requireNonNull(row.getString(1))).list();
    }

    // TODO-CASE a key is used once in its scope, and the refusal leaves the transaction usable
    @Test
    void aKeyIsUsedOnceInItsScope() {
        assertThat(consume("one", "key", NOW.plusSeconds(60))).isTrue();
        assertThat(consume("one", "key", NOW.plusSeconds(60))).isFalse();
        assertThat(consume("two", "key", NOW.plusSeconds(60))).isTrue();

        boolean other = inTransaction(() -> {
            assertThat(keys.consume("one", "key", NOW.plusSeconds(60), NOW)).isFalse();
            return keys.consume("one", "next", NOW.plusSeconds(60), NOW);
        });
        assertThat(other).isTrue();
        assertThat(tokens()).containsExactly("key", "key", "next");
    }

    // TODO-CASE of two transactions that use one key at once the second waits and is refused
    @Test
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void ofTwoUsesAtOnceOneIsAccepted() throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(lease.owner());

        Overlap<Boolean, Boolean> outcome = Overlap.of(lease.lockWaits(), manager, lease.owner(), LIMIT, () -> keys.consume("one", "key", NOW.plusSeconds(60), NOW),
                () -> consume("one", "key", NOW.plusSeconds(60)));

        assertThat(outcome.failure()).isNull();
        assertThat(outcome.first()).isTrue();
        assertThat(outcome.second()).isFalse();
        assertThat(tokens()).containsExactly("key");
    }

    // TODO-CASE a use without a transaction is refused and records nothing
    @Test
    void aUseNeedsATransaction() {
        assertThatThrownBy(() -> keys.consume("one", "key", NOW.plusSeconds(60), NOW)).isInstanceOf(IllegalStateException.class);
        assertThat(tokens()).isEmpty();
    }

    // TODO-CASE asking whether a key is used records nothing, sees the scope and the key, and still sees an expired record that was not pruned
    @Test
    void askingRecordsNothing() {
        assertThat(keys.isUsed("one", "key")).isFalse();
        assertThat(tokens()).isEmpty();

        assertThat(consume("one", "key", NOW.minusSeconds(60))).isTrue();

        assertThat(keys.isUsed("one", "key")).isTrue();
        assertThat(keys.isUsed("two", "key")).isFalse();
        assertThat(keys.isUsed("one", "other")).isFalse();
        assertThat(inTransaction(() -> keys.pruneExpired(NOW, 1))).isEqualTo(1);
        assertThat(keys.isUsed("one", "key")).isFalse();
    }

    // TODO-CASE a prune removes at most the batch of records that expired before now, the oldest first, and none for a batch of zero
    @Test
    void expiredRecordsArePrunedOldestFirst() {
        consume("one", "newer", NOW.minusSeconds(10));
        consume("one", "older", NOW.minusSeconds(20));
        consume("one", "at-now", NOW);
        consume("one", "later", NOW.plusSeconds(10));

        assertThat(inTransaction(() -> keys.pruneExpired(NOW, 0))).isZero();
        assertThat(inTransaction(() -> keys.pruneExpired(NOW, 1))).isEqualTo(1);
        assertThat(tokens()).containsExactly("at-now", "later", "newer");
        assertThat(inTransaction(() -> keys.pruneExpired(NOW, 10))).isEqualTo(1);
        assertThat(inTransaction(() -> keys.pruneExpired(NOW, 10))).isZero();
        assertThat(tokens()).containsExactly("at-now", "later");
    }
}
