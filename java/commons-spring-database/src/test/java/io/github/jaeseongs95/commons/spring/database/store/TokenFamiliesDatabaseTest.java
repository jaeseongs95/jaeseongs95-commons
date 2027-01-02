// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static io.github.jaeseongs95.commons.spring.database.store.StoreDatabase.BASE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.HeldTransaction;
import io.github.jaeseongs95.commons.test.database.Overlap;
import io.github.jaeseongs95.commons.test.database.RecordingDataSource;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** {@link TokenFamilies} on the database of the run, over tables whose columns are not those of any product. */
@DatabaseTest
@VeridgerKind("INT")
class TokenFamiliesDatabaseTest {
    private StoreDatabase db;
    private TokenFamilies.Family family;
    private TokenFamilies.Token token;
    private TokenFamilies families;

    @BeforeEach
    void makeTables(DatabaseLease lease) {
        db = new StoreDatabase(lease);
        String familyTable = db.table("families", "fam_id " + db.text(36) + " NOT NULL PRIMARY KEY, fam_owner " + db.text(64) + " NOT NULL, fam_created " + db.time()
                + " NOT NULL, fam_expires " + db.time() + " NOT NULL, fam_touched " + db.time() + " NOT NULL, fam_revoked " + db.time() + ", fam_by " + db.text(64)
                + ", fam_reason " + db.text(32));
        String tokenTable = db.table("tokens", "tok_hash " + db.text(64) + " NOT NULL PRIMARY KEY, tok_family " + db.text(36) + " NOT NULL, tok_issued " + db.time()
                + " NOT NULL, tok_rotated " + db.time());
        family = new TokenFamilies.Family(familyTable, "fam_id", "fam_created", "fam_expires", "fam_touched", "fam_revoked", "fam_by", "fam_reason");
        token = new TokenFamilies.Token(tokenTable, "tok_hash", "tok_family", "tok_issued", "tok_rotated");
        families = new TokenFamilies(db.jdbc, db.dialect, db.columns, family, token);
    }

    @AfterEach
    void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    private void family(String id, String owner, Instant expires) {
        db.committed().sql("INSERT INTO " + family.name() + " (fam_id, fam_owner, fam_created, fam_expires, fam_touched) VALUES (?, ?, ?, ?, ?)")
                .params(id, owner, db.at(BASE), db.at(expires), db.at(BASE)).update();
    }

    private void token(String hash, String familyId) {
        db.committed().sql("INSERT INTO " + token.name() + " (tok_hash, tok_family, tok_issued) VALUES (?, ?, ?)").params(hash, familyId, db.at(BASE)).update();
    }

    private LocalDateTime time(String column) {
        return db.committed().sql("SELECT " + column + " FROM " + family.name() + " WHERE fam_id = 'f1'").query(LocalDateTime.class).single();
    }

    private LocalDateTime rotatedAt(String hash) {
        return db.committed().sql("SELECT tok_rotated FROM " + token.name() + " WHERE tok_hash = ?").params(hash).query(LocalDateTime.class).single();
    }

    private List<String> familyIds() {
        return db.committed().sql("SELECT fam_id FROM " + family.name() + " ORDER BY fam_id").query((row, _) -> Objects.requireNonNull(row.getString(1))).list();
    }

    private List<String> hashes() {
        return db.committed().sql("SELECT tok_hash FROM " + token.name() + " ORDER BY tok_hash").query((row, _) -> Objects.requireNonNull(row.getString(1))).list();
    }

    // TODO-CASE of two transactions that rotate one token at once only the first succeeds
    @Test
    void aTokenIsRotatedByOneOfTwoAtOnce() throws Exception {
        token("a", "f1");

        Overlap<Boolean, Boolean> outcome = Overlap.of(db.lease.lockWaits(), db.manager(), db.lease.owner(), StoreDatabase.LIMIT,
                () -> families.rotate("a", BASE), () -> db.tx(() -> families.rotate("a", BASE.plusSeconds(1))));

        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.answered());
        assertEquals(db.at(BASE), rotatedAt("a"));
    }

    // TODO-CASE a rotation and a revocation stamped before the row began are written with the time it began
    @Test
    void anEndIsNeverBeforeTheBeginning() {
        family("f1", "ann", BASE.plusSeconds(60));
        token("early", "f1");
        token("late", "f1");

        assertTrue(db.yes(() -> families.rotateNotBeforeIssue("early", BASE.minusSeconds(30))));
        assertTrue(db.yes(() -> families.rotateNotBeforeIssue("late", BASE.plusSeconds(5))));
        assertFalse(db.yes(() -> families.rotateNotBeforeIssue("late", BASE.plusSeconds(6))));
        assertTrue(db.yes(() -> families.revoke("f1", BASE.minusSeconds(30), "ann", "LOGOUT")));
        assertFalse(db.yes(() -> families.revoke("f1", BASE.plusSeconds(30), "bob", "LOGOUT")));

        assertEquals(db.at(BASE), rotatedAt("early"));
        assertEquals(db.at(BASE.plusSeconds(5)), rotatedAt("late"));
        assertEquals(db.at(BASE), time("fam_revoked"));
        assertEquals("ann", db.committed().sql("SELECT fam_by FROM " + family.name()).query(String.class).single());
    }

    // TODO-CASE the locks of a live family and an unused token answer true also when nothing changes, and false when there is nothing to lock
    @Test
    void aLockAnswersTrueWhenNothingChanges() {
        family("f1", "ann", BASE.plusSeconds(60));
        family("over", "ann", BASE);
        token("a", "f1");

        db.run(() -> {
            assertTrue(families.lockLive("f1", BASE));
            assertTrue(families.lockLive("f1", BASE));
            assertTrue(families.lockUnrotated("a"));
            assertTrue(families.lockUnrotated("a"));
            assertFalse(families.lockLive("over", BASE));
            assertFalse(families.touch("over", BASE));
            assertTrue(families.touch("f1", BASE.plusSeconds(1)));
            assertTrue(families.touch("f1", BASE.plusSeconds(1)));
            assertTrue(families.rotate("a", BASE));
            assertFalse(families.lockUnrotated("a"));
        });
        assertEquals(db.at(BASE.plusSeconds(1)), time("fam_touched"));
    }

    // TODO-CASE capping the expiry of a family moves it forward and never later
    @Test
    void anExpiryIsNeverMovedLater() {
        family("f1", "ann", BASE.plusSeconds(60));

        assertFalse(db.yes(() -> families.capExpiry("f1", BASE.plusSeconds(90))));
        assertEquals(db.at(BASE.plusSeconds(60)), time("fam_expires"));
        assertTrue(db.yes(() -> families.capExpiry("f1", BASE.plusSeconds(30))));
        assertEquals(db.at(BASE.plusSeconds(30)), time("fam_expires"));
    }

    // TODO-CASE revoking by matching values takes expired families only when no time of liveness is given
    @Test
    void matchingFamiliesAreRevoked() {
        family("f1", "ann", BASE.plusSeconds(60));
        family("f2", "ann", BASE);
        family("f3", "bob", BASE.plusSeconds(60));

        assertEquals(1, db.count(() -> families.revokeMatching(Map.of("fam_owner", "ann"), BASE, BASE, "owner", "REVOKED")));
        assertEquals(1, db.count(() -> families.revokeMatching(Map.of("fam_owner", "ann"), null, BASE, "owner", "REVOKED")));
        assertEquals(1, db.count(() -> families.revokeMatching(Map.of(), null, BASE, "owner", "REVOKED")));
    }

    // TODO-CASE pruning deletes families revoked or expired before the cutoff with their tokens, and keeps the rest
    @Test
    void oldFamiliesArePrunedWithTheirTokens() {
        family("expired", "ann", BASE.minusSeconds(60));
        family("revoked", "ann", BASE.plusSeconds(600));
        family("recent", "ann", BASE.plusSeconds(600));
        family("live", "ann", BASE.plusSeconds(600));
        assertTrue(db.yes(() -> families.revoke("revoked", BASE, "ann", "LOGOUT")));
        assertTrue(db.yes(() -> families.revoke("recent", BASE.plusSeconds(100), "ann", "LOGOUT")));
        token("a", "expired");
        token("b", "revoked");
        token("c", "live");
        Instant cutoff = BASE.plusSeconds(50);

        assertEquals(new TokenFamilies.Pruned(0, 0), db.tx(() -> families.prune(cutoff, 0, TokenFamilies.OpenTokens.IGNORE)));
        assertEquals(new TokenFamilies.Pruned(1, 1), db.tx(() -> families.prune(cutoff, 1, TokenFamilies.OpenTokens.IGNORE)));
        assertEquals(List.of("live", "recent", "revoked"), familyIds());
        assertEquals(new TokenFamilies.Pruned(1, 1), db.tx(() -> families.prune(cutoff, 10, TokenFamilies.OpenTokens.LOCK_FIRST)));
        assertEquals(List.of("live", "recent"), familyIds());
        assertEquals(List.of("c"), hashes());
    }

    // TODO-CASE a family revoked while a pruning waits for its row is kept with its tokens for its retention
    @Test
    void aFamilyRevokedWhileThePruningWorksIsKept() throws Exception {
        family("f1", "ann", BASE.minusSeconds(60));
        token("a", "f1");

        try (HeldTransaction revoking = HeldTransaction.on(db.lease.owner())) {
            revoking.sql("UPDATE " + family.name() + " SET fam_revoked = ? WHERE fam_id = 'f1'").params(db.at(BASE.plusSeconds(1))).update();
            Future<TokenFamilies.Pruned> pruning = revoking.startBehind(db.lease.lockWaits(), StoreDatabase.LIMIT,
                    () -> db.tx(() -> families.prune(BASE, 10, TokenFamilies.OpenTokens.IGNORE)));
            revoking.commit();

            assertEquals(new TokenFamilies.Pruned(0, 0), pruning.get(StoreDatabase.LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
        assertEquals(List.of("f1"), familyIds());
        assertEquals(List.of("a"), hashes());
    }

    // TODO-CASE a family that gets a new unused token while the others are locked is left by a pruning that locks them first
    @Test
    void aFamilyWithATokenThatAppearsMeanwhileIsLeft() {
        family("f1", "ann", BASE.minusSeconds(60));
        family("f2", "ann", BASE.minusSeconds(60));
        token("a", "f1");
        token("b", "f2");
        RecordingDataSource watched = new RecordingDataSource(db.lease.owner());
        TokenFamilies watchedFamilies = new TokenFamilies(JdbcClient.create(watched), db.dialect, db.columns, family, token);
        AtomicInteger looks = new AtomicInteger();
        // The second look for unused tokens comes after the first ones were locked; the new token is committed just before it.
        watched.watch(sql -> {
            if (sql.startsWith("SELECT tok_family, tok_hash ") && looks.incrementAndGet() == 2) {
                insertOnItsOwnConnection();
            }
        });

        TokenFamilies.Pruned pruned = TestSql.on(watched).inTransaction(() -> watchedFamilies.prune(BASE, 10, TokenFamilies.OpenTokens.LOCK_FIRST));

        assertEquals(2, looks.get());
        assertEquals(new TokenFamilies.Pruned(1, 1), pruned);
        assertEquals(List.of("f2"), familyIds());
        assertEquals(List.of("b", "c"), hashes());
    }

    private void insertOnItsOwnConnection() {
        try (HeldTransaction other = HeldTransaction.on(db.lease.owner())) {
            other.sql("INSERT INTO " + token.name() + " (tok_hash, tok_family, tok_issued) VALUES (?, ?, ?)").params("c", "f2", db.at(BASE)).update();
            other.commit();
        } catch (SQLException failed) {
            throw new IllegalStateException(failed);
        }
    }
}
