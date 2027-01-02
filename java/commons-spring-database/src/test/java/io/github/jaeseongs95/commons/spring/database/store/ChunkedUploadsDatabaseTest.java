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
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** {@link ChunkedUploads} on the database of the run, over a table whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class ChunkedUploadsDatabaseTest {
    private StoreDatabase db;
    private String table;
    private ChunkedUploads uploads;

    @BeforeEach
    void makeTable(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        table = db.table("uploads", "up_id " + db.text(36) + " NOT NULL PRIMARY KEY, up_group " + db.text(36) + " NOT NULL, up_status " + db.text(16)
                + " NOT NULL, up_next " + db.number() + " NOT NULL, up_stored " + db.number() + " NOT NULL, up_received " + db.number() + " NOT NULL, up_digest "
                + db.text(64) + ", up_file " + db.text(32) + " NOT NULL, up_declared " + db.number() + " NOT NULL, up_expires " + db.time() + " NOT NULL, up_written "
                + db.time() + " NOT NULL");
        uploads = new ChunkedUploads(db.jdbc, db.dialect, db.columns, new ChunkedUploads.Table(table, "up_id", "up_group", "up_status", "up_next", "up_stored",
                "up_received", "up_digest", "up_file", "up_declared", "up_expires", "up_written"), new ChunkedUploads.States("OPEN", "DONE"));
    }

    @AfterEach
    void dropTable() {
        if (db != null) {
            db.close();
        }
    }

    private void insert(String id, String bundle, long declared, Instant expires) {
        db.committed().sql("INSERT INTO " + table + " (up_id, up_group, up_status, up_next, up_stored, up_received, up_file, up_declared, up_expires, up_written) "
                + "VALUES (?, ?, 'OPEN', 0, 0, 0, ?, ?, ?, ?)")
                .params(id, bundle, "file-" + id, declared, db.at(expires), db.at(BASE)).update();
    }

    private boolean advance(String id, long sequence, Instant now) {
        return db.yes(() -> uploads.advance(id, sequence, 10, 8, "digest", BASE.plusSeconds(120), now));
    }

    private LocalDateTime expiry(String id) {
        return db.committed().sql("SELECT up_expires FROM " + table + " WHERE up_id = ?").params(id).query(LocalDateTime.class).single();
    }

    // TODO-CASE a chunk is counted only for the expected number of an open upload that has not expired
    @Test
    void aChunkIsCountedOnce() {
        insert("a", "b", 100, BASE.plusSeconds(60));

        assertFalse(advance("a", 1, BASE));
        assertFalse(advance("a", 0, BASE.plusSeconds(60)));
        assertTrue(advance("a", 0, BASE));
        assertFalse(advance("a", 0, BASE));
        assertFalse(db.yes(() -> uploads.restart("a", 0, "other", BASE)));
        assertTrue(db.yes(() -> uploads.restart("a", 1, "other", BASE)));
        assertEquals(0, db.committed().sql("SELECT up_next + up_stored + up_received FROM " + table).query(Long.class).single());
        assertEquals(Set.of("other"), db.tx(() -> uploads.heldStorageKeys(List.of("other", "file-a", "none"))));
        assertEquals(Set.of(), db.tx(() -> uploads.heldStorageKeys(List.of())));
    }

    // TODO-CASE the empty file of an upload of size 0 is taken once
    @Test
    void anEmptyFileIsTakenOnce() {
        insert("empty", "b", 0, BASE.plusSeconds(60));
        insert("sized", "b", 1, BASE.plusSeconds(60));

        assertFalse(db.yes(() -> uploads.takeEmpty("sized", "none", BASE)));
        assertFalse(db.yes(() -> uploads.takeEmpty("empty", "none", BASE.plusSeconds(60))));
        assertTrue(db.yes(() -> uploads.takeEmpty("empty", "none", BASE)));
        assertFalse(db.yes(() -> uploads.takeEmpty("empty", "none", BASE)));
    }

    // TODO-CASE a finished upload is changed by nothing and no longer counts as open
    @Test
    void aFinishedUploadIsNotChanged() {
        insert("a", "b", 100, BASE.plusSeconds(60));
        insert("c", "b", 7, BASE.plusSeconds(60));
        assertEquals(107, db.total(uploads::declaredOpenBytes));

        assertTrue(db.yes(() -> uploads.complete("a", 100, BASE)));

        assertFalse(db.yes(() -> uploads.complete("a", 100, BASE)));
        assertFalse(advance("a", 0, BASE));
        assertFalse(db.yes(() -> uploads.restart("a", 0, "other", BASE)));
        assertEquals(1, db.count(() -> uploads.extendBundle("b", BASE.plusSeconds(600), BASE)));
        assertEquals(db.at(BASE.plusSeconds(60)), expiry("a"));
        assertEquals(db.at(BASE.plusSeconds(600)), expiry("c"));
        assertFalse(db.yes(() -> uploads.deleteExpired("a", BASE.plusSeconds(900))));
        assertEquals(7, db.total(uploads::declaredOpenBytes));
    }

    // TODO-CASE the expired open uploads are listed earliest first up to the limit and deleted from their expiry on
    @Test
    void expiredUploadsAreListedAndDeleted() {
        insert("late", "b", 1, BASE);
        insert("early", "b", 1, BASE.minusSeconds(5));
        insert("live", "b", 1, BASE.plusSeconds(5));

        assertEquals(List.of("early", "late"), db.tx(() -> uploads.expired(List.of("up_id"), (row, _) -> row.getString(1), BASE, 10)));
        assertEquals(List.of("early"), db.tx(() -> uploads.expired(List.of("up_id"), (row, _) -> row.getString(1), BASE, 1)));
        assertEquals(List.of(), db.tx(() -> uploads.expired(List.of("up_id"), (row, _) -> row.getString(1), BASE, 0)));
        assertFalse(db.yes(() -> uploads.deleteExpired("live", BASE)));
        assertTrue(db.yes(() -> uploads.deleteExpired("late", BASE)));
        assertFalse(db.yes(() -> uploads.deleteExpired("late", BASE)));
    }
}
