// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.io.Serial;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Transactions of one thread with no resource behind them; Spring's own base class does the synchronization, the suspension and the resumption. */
public final class ThreadTransactions extends AbstractPlatformTransactionManager {
    @Serial
    private static final long serialVersionUID = 1L;
    private transient boolean open;

    @Override
    protected Object doGetTransaction() {
        return new Object();
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
        return open;
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        open = true;
    }

    @Override
    protected Object doSuspend(Object transaction) {
        open = false;
        return true;
    }

    @Override
    protected void doResume(@Nullable Object transaction, Object suspended) {
        open = true;
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        open = false;
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        open = false;
    }
}
