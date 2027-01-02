// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static io.github.jaeseongs95.commons.spring.database.store.StoreDatabase.BASE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** {@link SingleUseRows} on the database of the run, over a table whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class SingleUseRowsDatabaseTest {
    private StoreDatabase db;
    private @Untainted String table;
    private SingleUseRows rows;

    @BeforeEach
    void makeTable(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        table = db.table("one_time", "cod_key " + db.text(64) + " NOT NULL PRIMARY KEY, cod_owner " + db.text(64) + " NOT NULL, cod_used " + db.time() + ", cod_family "
                + db.text(36) + ", cod_expires " + db.time() + " NOT NULL");
        rows = new SingleUseRows(db.jdbc, db.dialect, db.columns, new SingleUseRows.Table(table, "cod_key", "cod_used", "cod_expires"));
    }

    @AfterEach
    void dropTable() {
        if (db != null) {
            db.close();
        }
    }

    private void insert(String key, Instant expires) {
        db.committed().sql("INSERT INTO " + table + " (cod_key, cod_owner, cod_expires) VALUES (?, 'ann', ?)").params(key, db.at(expires)).update();
    }

    private boolean spend(String key, Instant now, String owner) {
        return rows.spend(key, now, Map.of("cod_owner", owner), Map.of("cod_used", now, "cod_family", "f1"));
    }

    private List<String> keys() {
        return db.committed().sql("SELECT cod_key FROM " + table + " ORDER BY cod_key").query((row, _) -> Objects.requireNonNull(row.getString(1))).list();
    }

    private LocalDateTime expiry(String key) {
        return db.committed().sql("SELECT cod_expires FROM " + table + " WHERE cod_key = ?").params(key).query(LocalDateTime.class).single();
    }

    // TODO-CASE a row is spent once, only before its expiry and only with the matching values
    @Test
    void aRowIsSpentOnceBeforeItsExpiry() {
        insert("a", BASE.plusSeconds(60));

        assertFalse(db.yes(() -> spend("a", BASE.plusSeconds(60), "ann")), "an expiry equal to now has passed");
        assertFalse(db.yes(() -> spend("a", BASE, "bob")));
        assertFalse(db.yes(() -> spend("unknown", BASE, "ann")));
        assertTrue(db.yes(() -> spend("a", BASE, "ann")));
        assertFalse(db.yes(() -> spend("a", BASE, "ann")));
        assertEquals("f1", db.committed().sql("SELECT cod_family FROM " + table).query(String.class).single());
        assertEquals(db.at(BASE), db.committed().sql("SELECT cod_used FROM " + table).query(LocalDateTime.class).single());
    }

    // TODO-CASE of two transactions that spend one row at once only the first succeeds
    @Test
    void twoTransactionsCannotBothSpendARow() throws Exception {
        insert("a", BASE.plusSeconds(60));

        Overlap<Boolean, Boolean> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT, () -> spend("a", BASE, "ann"),
                () -> db.tx(() -> spend("a", BASE, "ann")));

        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.answered());
    }

    // TODO-CASE ending the open rows moves the expiry of unused live rows only
    @Test
    void onlyOpenLiveRowsAreEnded() {
        insert("live", BASE.plusSeconds(60));
        insert("spent", BASE.plusSeconds(60));
        insert("over", BASE.minusSeconds(60));
        assertTrue(db.yes(() -> spend("spent", BASE, "ann")));

        assertEquals(1, db.count(() -> rows.expireOpen(BASE)));

        assertEquals(db.at(BASE), expiry("live"));
        assertEquals(db.at(BASE.plusSeconds(60)), expiry("spent"));
        assertEquals(db.at(BASE.minusSeconds(60)), expiry("over"));
    }

    // TODO-CASE pruning by expiry deletes the earliest rows before the cutoff, at most the batch
    @Test
    void expiredRowsArePrunedEarliestFirst() {
        insert("later", BASE.minusSeconds(1));
        insert("earliest", BASE.minusSeconds(2));
        insert("at", BASE);

        assertEquals(0, db.count(() -> rows.pruneExpired(BASE, 0)));
        assertEquals(1, db.count(() -> rows.pruneExpired(BASE, 1)));
        assertEquals(List.of("at", "later"), keys());
        assertEquals(1, db.count(() -> rows.pruneExpired(BASE, 10)));
        assertEquals(List.of("at"), keys());
    }

    // TODO-CASE pruning of expired or spent rows takes a row that expires now and a spent row, and keeps an open one
    @Test
    void expiredOrSpentRowsArePruned() {
        insert("at", BASE);
        insert("open", BASE.plusSeconds(60));
        insert("spent", BASE.plusSeconds(60));
        assertTrue(db.yes(() -> spend("spent", BASE.minusSeconds(1), "ann")));

        assertEquals(0, db.count(() -> rows.pruneExpiredOrSpent(BASE, 0)));
        assertEquals(2, db.count(() -> rows.pruneExpiredOrSpent(BASE, 10)));
        assertEquals(List.of("open"), keys());
    }
}
