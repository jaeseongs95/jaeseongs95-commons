// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import java.time.Duration;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** The table lock on the database of the run: another transaction's write waits for it, and a product without such a lock says so. */
@DatabaseTest
class TableLocksDatabaseTest {
    private static final String TABLE = "table_locked";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;

    private DatabaseLease lease;

    @BeforeEach
    void makeTable(DatabaseLease database) throws SQLException {
        lease = database;
        try (Connection connection = TestSql.connect(database.owner())) {
            TestTables.ensureSchema(connection);
            TestTables.drop(connection, TABLE);
            TestTables.execute(connection, "CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY)");
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            TestTables.drop(connection, TABLE);
        }
    }

    // TODO-CASE a write of another transaction waits for the table lock, or the product answers that it has none
    @Test
    void aWriteOfAnotherTransactionWaitsForTheTableLock() throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(lease.owner());
        TransactionTemplate transaction = new TransactionTemplate(manager);
        if (lease.product().dialect().lockTableExclusive(QUALIFIED).isEmpty()) {
            DatabaseException refused = assertThrows(DatabaseException.class,
                    () -> transaction.executeWithoutResult(_ -> TableLocks.exclusive(lease.owner(), QUALIFIED)));
            assertEquals(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, refused.code());
            return;
        }
        JdbcClient jdbc = JdbcClient.create(lease.owner());

        Overlap<Boolean, Integer> outcome = Overlap.of(lease.lockWaits(), manager, lease.owner(), Duration.ofSeconds(120), () -> {
            TableLocks.exclusive(lease.owner(), QUALIFIED);
            return true;
        }, () -> transaction.execute(_ -> jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update()));

        assertNull(outcome.failure());
        assertEquals(1, outcome.second());
        assertEquals(List.of(1), jdbc.sql("SELECT id FROM " + QUALIFIED).query(Integer.class).list());
    }

    // TODO-CASE a table lock outside a transaction or of a name that is no table is refused
    @Test
    void aLockNeedsATransactionAndATableName() {
        assertThrows(IllegalStateException.class, () -> TableLocks.exclusive(lease.owner(), QUALIFIED));
        assertThrows(IllegalArgumentException.class, () -> TableLocks.exclusive(lease.owner(), "a; DROP TABLE b"));
    }
}
