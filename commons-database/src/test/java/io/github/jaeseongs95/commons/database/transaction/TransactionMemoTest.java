// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** What a transaction read is used again until the transaction ends, and no longer. */
class TransactionMemoTest {
    private final TransactionMemo memo = new TransactionMemo();
    private final AtomicInteger reads = new AtomicInteger();
    private final ThreadTransactions transactions = new ThreadTransactions();
    private final TransactionTemplate transaction = new TransactionTemplate(transactions);

    private int read() {
        return memo.get("key", Integer.class, reads::incrementAndGet);
    }

    private int inTransaction(IntSupplier body) {
        return transaction.execute(_ -> body.getAsInt());
    }

    @Test
    void aTransactionReadsOnceAndTheNextOneReadsAnew() {
        assertEquals(2, inTransaction(() -> read() + read()));
        assertEquals(4, inTransaction(() -> read() + read()));
    }

    @Test
    void nothingIsKeptOutsideATransaction() {
        assertEquals(1, read());
        assertEquals(2, read());
    }

    @Test
    void aTransactionThatRolledBackLeavesNothing() {
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(_ -> {
            read();
            throw new IllegalStateException("rolled back");
        }));
        assertEquals(2, inTransaction(this::read));
    }

    @Test
    void aForgottenValueIsReadAgainInTheSameTransaction() {
        transaction.executeWithoutResult(_ -> {
            assertEquals(1, read());
            memo.forget();
            assertEquals(2, read());
        });
    }

    @Test
    void aTransactionInsideAnotherHasItsOwnValuesAndTheOuterOneKeepsIts() {
        TransactionTemplate own = new TransactionTemplate(transactions);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.executeWithoutResult(_ -> {
            assertEquals(1, read());
            own.executeWithoutResult(_ -> assertEquals(2, read()));
            assertEquals(1, read());
        });
    }

    @Test
    void anActionThatFailedRunsAgain() {
        transaction.executeWithoutResult(_ -> {
            assertThrows(IllegalStateException.class, () -> memo.once("action", () -> {
                reads.incrementAndGet();
                throw new IllegalStateException("refused");
            }));
            memo.once("action", reads::incrementAndGet);
            memo.once("action", reads::incrementAndGet);
        });
        assertEquals(2, reads.get());
    }
}
