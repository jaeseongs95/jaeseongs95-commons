// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.spring.database.work.IdempotentCalls;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptRefusals;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore;
import io.github.jaeseongs95.commons.spring.database.work.ResponseFormat;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.DisabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** {@link ReceiptRows}, alone and under {@link IdempotentCalls}, on the database of the run, over a table whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class ReceiptRowsDatabaseTest {
    private static final String H2_DUPLICATE_KEY = "H2 retries a duplicate of an uncommitted key of a unique index without waiting on its transaction, so the wait cannot be observed";
    private StoreDatabase db;
    private @Untainted String table;
    private ReceiptRows receipts;

    @BeforeEach
    void makeTable(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        table = db.table("receipts", "rc_author " + db.text(64) + " NOT NULL, rc_key " + db.text(64) + " NOT NULL, rc_call " + db.text(16) + " NOT NULL, rc_digest "
                + db.text(64) + " NOT NULL, rc_way " + db.text(16) + " NOT NULL, rc_answer " + db.types().clobType() + ", rc_at " + db.time()
                + " NOT NULL, PRIMARY KEY (rc_author, rc_key)");
        receipts = new ReceiptRows(db.jdbc, db.template, db.dialect, db.columns, Clock.fixed(StoreDatabase.BASE, ZoneOffset.UTC),
                new ReceiptRows.Table(table, "rc_author", "rc_key", "rc_call", "rc_digest", "rc_way", "rc_answer", "rc_at"));
    }

    @AfterEach
    void dropTable() {
        if (db != null) {
            db.close();
        }
    }

    private static ReceiptStore.Call call(String author, String key, String operation) {
        return new ReceiptStore.Call(author, key, operation, "d1", "direct");
    }

    private boolean reserve(String author, String key, String operation) {
        return receipts.reserve(call(author, key, operation));
    }

    private Optional<String> storedCall(String key) {
        return receipts.find("ann", key).map(receipt -> receipt.call().operation());
    }

    // TODO-CASE a key is reserved once by its author, and the transaction goes on after a refused reservation
    @Test
    void aKeyIsReservedOnce() {
        db.run(() -> {
            assertTrue(reserve("ann", "k", "first"));
            assertFalse(reserve("ann", "k", "second"));
            assertTrue(reserve("bob", "k", "other"));
            assertEquals(Optional.of("first"), storedCall("k"));
        });
        assertEquals(Optional.empty(), db.tx(() -> storedCall("none")));
        assertEquals(Optional.of(new ReceiptStore.Receipt(call("ann", "k", "first"), null)), db.tx(() -> receipts.find("ann", "k")));
        assertEquals(2, db.committed().sql("SELECT COUNT(*) FROM " + table + " WHERE rc_at = ?").param(db.at(StoreDatabase.BASE)).query(Integer.class).single());
    }

    // TODO-CASE of two reservations of one key at once the second waits and is refused
    @Test
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void theSecondReservationAtOnceIsRefused() throws Exception {
        Overlap<Boolean, Optional<String>> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT,
                () -> reserve("ann", "k", "first"), () -> db.tx(() -> {
                    assertFalse(reserve("ann", "k", "second"));
                    return storedCall("k");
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
        assertEquals(1, db.count(() -> receipts.finishAll(List.of(new ReceiptStore.Finished("ann", "b", "done"), new ReceiptStore.Finished("ann", "a", "again")))));
        assertEquals(-1, db.count(() -> receipts.finishAll(List.of(new ReceiptStore.Finished("ann", "c", "done")))));
    }

    // TODO-CASE a call writes once: sent again it gets the stored response, and a write that failed leaves its key free
    @Test
    void aCallWritesOnce() {
        IdempotentCalls calls = calls();
        AtomicInteger writes = new AtomicInteger();
        Supplier<String> write = () -> "written " + writes.incrementAndGet();

        assertThrows(IllegalStateException.class, () -> db.run(() -> calls.once(call("ann", "k", "save"), String.class, () -> {
            throw new IllegalStateException("the write failed");
        })));
        assertEquals("written 1", db.tx(() -> calls.once(call("ann", "k", "save"), String.class, write)));
        assertEquals("written 1", db.tx(() -> calls.once(call("ann", "k", "save"), String.class, write)));
        assertThrows(UnsupportedOperationException.class, () -> db.tx(() -> calls.once(call("ann", "k", "link"), String.class, write)));
        assertEquals(1, writes.get());
    }

    // TODO-CASE of two identical calls at once the second waits for the first and gets its response
    @Test
    void theSecondCallAtOnceGetsTheFirstResponse() throws Exception {
        IdempotentCalls calls = calls();

        Overlap<String, String> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT,
                () -> calls.once(call("ann", "k", "save"), String.class, () -> "first"),
                () -> db.tx(() -> calls.once(call("ann", "k", "save"), String.class, () -> "second")));

        assertEquals("first", outcome.first());
        assertEquals("first", outcome.answered());
    }

    /** Text responses kept as they are; every refusal is an unsupported operation. */
    private IdempotentCalls calls() {
        ResponseFormat text = new ResponseFormat() {
            @Override
            public String write(Object response) {
                return (String) response;
            }

            @Override
            public <R> R read(String stored, Class<R> type) {
                return type.cast(stored);
            }
        };
        ReceiptRefusals refusals = new ReceiptRefusals() {
            @Override
            public RuntimeException conflict(ReceiptStore.Call call) {
                return new UnsupportedOperationException("conflict");
            }

            @Override
            public RuntimeException duplicateKey(ReceiptStore.Call call) {
                return new UnsupportedOperationException("duplicate");
            }

            @Override
            public RuntimeException incomplete(ReceiptStore.Call call) {
                return new UnsupportedOperationException("incomplete");
            }

            @Override
            public RuntimeException unfinished(String author, String key) {
                return new UnsupportedOperationException("unfinished");
            }
        };
        return new IdempotentCalls(receipts, text, refusals);
    }
}
