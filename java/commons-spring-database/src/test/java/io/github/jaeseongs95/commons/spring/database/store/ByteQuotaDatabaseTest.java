// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** {@link ByteQuota} on the database of the run, over a table whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class ByteQuotaDatabaseTest {
    private StoreDatabase db;
    private @Untainted String table;
    private ByteQuota quota;

    @BeforeEach
    void makeTable(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        table = db.table("quota", "q_id " + db.types().integerType() + " NOT NULL PRIMARY KEY, q_turn " + db.number() + " NOT NULL, q_open " + db.number()
                + " NOT NULL, q_held " + db.number() + " NOT NULL");
        quota = quota(1);
    }

    @AfterEach
    void dropTable() {
        if (db != null) {
            db.close();
        }
    }

    private ByteQuota quota(int row) {
        return new ByteQuota(db.jdbc, new ByteQuota.Table(table, "q_id", "q_turn", "q_open", "q_held"), row);
    }

    private void insertRow() {
        db.committed().sql("INSERT INTO " + table + " (q_id, q_turn, q_open, q_held) VALUES (1, 0, 0, 0)").update();
    }

    // TODO-CASE the counts of the quota row are added to and replaced, and a missing row is answered as false
    @Test
    void theCountsAreKeptOnTheOneRow() {
        insertRow();

        assertTrue(db.yes(() -> quota.add(10, 0)));
        assertTrue(db.yes(() -> quota.add(-4, 4)));
        assertEquals(new ByteQuota.Counters(6, 4), db.tx(quota::read));
        assertTrue(db.yes(() -> quota.set(1, 2)));
        assertEquals(new ByteQuota.Counters(1, 2), db.tx(quota::read));
        ByteQuota missing = quota(2);
        assertFalse(db.yes(missing::lock));
        assertFalse(db.yes(() -> missing.add(1, 1)));
        assertFalse(db.yes(() -> missing.set(1, 1)));
    }

    // TODO-CASE a second writer waits for the lock of the quota row until the first one commits
    @Test
    void writersQueueOnTheLock() throws Exception {
        insertRow();

        Overlap<Boolean, Boolean> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT, quota::lock, () -> db.tx(quota::lock));

        assertTrue(outcome.first());
        assertEquals(Boolean.TRUE, outcome.answered());
        assertEquals(2, db.committed().sql("SELECT q_turn FROM " + table).query(Long.class).single());
    }
}
