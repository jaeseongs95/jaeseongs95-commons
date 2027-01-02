// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.DisabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** {@link ReceiptRows} on the database of the run, over a table whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class ReceiptRowsDatabaseTest {
    private static final String H2_DUPLICATE_KEY = "H2 retries a duplicate of an uncommitted key of a unique index without waiting on its transaction, so the wait cannot be observed";
    private StoreDatabase db;
    private String table;
    private ReceiptRows receipts;

    @BeforeEach
    void makeTable(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        table = db.table("receipts", "rc_author " + db.text(64) + " NOT NULL, rc_key " + db.text(64) + " NOT NULL, rc_call " + db.text(16) + " NOT NULL, rc_answer "
                + db.types().clobType() + ", PRIMARY KEY (rc_author, rc_key)");
        receipts = new ReceiptRows(db.jdbc, db.template, db.dialect, new ReceiptRows.Table(table, "rc_author", "rc_key", "rc_answer"));
    }

    @AfterEach
    void dropTable() {
        if (db != null) {
            db.close();
        }
    }

    private boolean reserve(String author, String key, String call) {
        return receipts.reserve(Map.of("rc_author", author, "rc_key", key, "rc_call", call));
    }

    private Optional<String> storedCall(String author, String key) {
        return receipts.find(author, key, List.of("rc_call"), (row, _) -> row.getString(1));
    }

    // TODO-CASE a key is reserved once by its author, and the transaction goes on after a refused reservation
    @Test
    void aKeyIsReservedOnce() {
        db.run(() -> {
            assertTrue(reserve("ann", "k", "first"));
            assertFalse(reserve("ann", "k", "second"));
            assertTrue(reserve("bob", "k", "other"));
            assertEquals(Optional.of("first"), storedCall("ann", "k"));
        });
        assertEquals(Optional.empty(), db.tx(() -> storedCall("ann", "none")));
    }

    // TODO-CASE of two reservations of one key at once the second waits and is refused
    @Test
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void theSecondReservationAtOnceIsRefused() throws Exception {
        Overlap<Boolean, Optional<String>> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT,
                () -> reserve("ann", "k", "first"), () -> db.tx(() -> {
                    assertFalse(reserve("ann", "k", "second"));
                    return storedCall("ann", "k");
                }));

        assertTrue(outcome.first());
        assertEquals(Optional.of("first"), outcome.answered());
    }

    // TODO-CASE a response is written once, and a batch answers the first receipt it could not finish
    @Test
    void aResponseIsWrittenOnce() {
        db.run(() -> {
            reserve("ann", "a", "call");
            reserve("ann", "b", "call");
            reserve("ann", "c", "call");
        });

        assertTrue(db.yes(() -> receipts.finish("ann", "a", "done")));
        assertFalse(db.yes(() -> receipts.finish("ann", "a", "again")));
        assertFalse(db.yes(() -> receipts.finish("ann", "none", "done")));
        assertEquals("done", db.committed().sql("SELECT rc_answer FROM " + table + " WHERE rc_key = 'a'").query(String.class).single());
        assertEquals(-1, db.count(() -> receipts.finishAll(List.of())));
        assertEquals(1, db.count(() -> receipts.finishAll(List.of(new ReceiptRows.Finished("ann", "b", "done"), new ReceiptRows.Finished("ann", "a", "again")))));
        assertEquals(-1, db.count(() -> receipts.finishAll(List.of(new ReceiptRows.Finished("ann", "c", "done")))));
    }
}
