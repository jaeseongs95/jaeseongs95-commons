// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.ResourceHolderSupport;
import org.springframework.transaction.support.ResourceHolderSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * What one transaction has read already and may use again until it ends: a use case is composed of services that each ask for the same thing, and each question was a round trip to the
 * database, so the time of the use case grew with the number of them. Nothing is kept past the end of the transaction, and a transaction that suspends this one has a memo of its own
 * (Spring's {@link ResourceHolderSynchronization}). Outside a transaction every call reads.
 *
 * <p>Only for a value that this transaction may see as it was at its first read; the owner of the value forgets it ({@link #forget}) where it writes it or takes a lock to read it anew.
 */
public final class TransactionMemo {
    /** Creates a transaction-scoped memo. */
    public TransactionMemo() {
    }

    /**
     * The answer of {@code read}, which runs on the first call for {@code key} in this transaction. An answer of null is not kept.
     *
     * @param <T> the value type
     * @param key the lookup key within the transaction
     * @param type the non-null runtime class of the value
     * @param read the supplier executed on a cache miss
     * @return the cached or freshly read value
     */
    public <T extends @Nullable Object> T get(Object key, Class<@NonNull T> type, Supplier<T> read) {
        Values values = values();
        if (values == null) {
            return read.get();
        }
        Object kept = values.byKey.get(key);
        if (kept != null) {
            return type.cast(kept);
        }
        T answer = read.get();
        if (answer != null) {
            values.byKey.put(key, answer);
        }
        return answer;
    }

    /**
     * Runs {@code action} unless it already ran to its end for {@code key} in this transaction.
     *
     * @param key the deduplication key within the transaction
     * @param action the action to run at most once per transaction
     */
    public void once(Object key, Runnable action) {
        get(key, Boolean.class, () -> {
            action.run();
            return true;
        });
    }

    /** Forgets everything of this transaction: the next call reads. */
    public void forget() {
        if (TransactionSynchronizationManager.getResource(this) instanceof Values values) {
            values.byKey.clear();
        }
    }

    private @Nullable Values values() {
        if (TransactionSynchronizationManager.getResource(this) instanceof Values bound) {
            return bound;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return null;
        }
        Values made = new Values();
        TransactionSynchronizationManager.bindResource(this, made);
        TransactionSynchronizationManager.registerSynchronization(new ResourceHolderSynchronization<>(made, this) {
        });
        return made;
    }

    private static final class Values extends ResourceHolderSupport {
        private final Map<Object, Object> byKey = new HashMap<>();
    }
}
