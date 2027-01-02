// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static io.github.jaeseongs95.commons.spring.database.store.StoreDatabase.BASE;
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

/** {@link SignatureCounters} on the database of the run, over tables whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class SignatureCountersDatabaseTest {
    private StoreDatabase db;
    private @Untainted String counterTable;
    private @Untainted String revocationTable;
    private SignatureCounters counters;

    @BeforeEach
    void makeTables(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        counterTable = db.table("counters", "ctr_id " + db.text(64) + " NOT NULL PRIMARY KEY, ctr_value " + db.number() + " NOT NULL, ctr_written " + db.time() + " NOT NULL");
        revocationTable = db.table("revoked", "rev_id " + db.text(64) + " NOT NULL PRIMARY KEY");
        counters = new SignatureCounters(db.jdbc, db.columns, new SignatureCounters.Table(counterTable, "ctr_id", "ctr_value", "ctr_written"),
                new SignatureCounters.Revocations(revocationTable, "rev_id"));
    }

    @AfterEach
    void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    private boolean advance(String id, long count) {
        return db.yes(() -> counters.advance(id, count, BASE));
    }

    // TODO-CASE a counter accepts a larger count or 0 after 0, and nothing else, and nothing once revoked
    @Test
    void aCounterOnlyGrows() {
        db.run(() -> counters.start("a", 0, BASE));

        assertTrue(advance("a", 0));
        assertTrue(advance("a", 0));
        assertFalse(advance("a", -1));
        assertTrue(advance("a", 7));
        assertFalse(advance("a", 7));
        assertFalse(advance("a", 6));
        assertFalse(advance("a", 0));
        assertFalse(advance("unknown", 1));
        db.committed().sql("INSERT INTO " + revocationTable + " (rev_id) VALUES ('a')").update();
        assertFalse(advance("a", 8));
        assertEquals(7, db.committed().sql("SELECT ctr_value FROM " + counterTable).query(Long.class).single());
    }

    // TODO-CASE of two sign-ins at once the lower counter that comes second is refused
    @Test
    void theLowerOfTwoSignInsAtOnceIsRefused() throws Exception {
        db.run(() -> counters.start("a", 1, BASE));

        Overlap<Boolean, Boolean> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT,
                () -> counters.advance("a", 5, BASE), () -> advance("a", 4));

        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.answered());
    }
}
