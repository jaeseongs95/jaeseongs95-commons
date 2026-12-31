// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.util.Objects;

import javax.sql.DataSource;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Checks whether the calling thread holds an active transaction bound to a specific database
 * resource. Callers that only need this check do not have to reference {@code javax.sql.DataSource}.
 */
@FunctionalInterface
public interface DatabaseTransactionBinding {
    /**
     * Checks whether the calling thread currently holds an active transaction bound to the target
     * data source.
     *
     * @return {@code true} if an active transaction is bound to the data source resource
     */
    boolean isActive();

    /**
     * Returns a binding check backed by Spring's {@link TransactionSynchronizationManager} for
     * {@code dataSource}.
     *
     * @param dataSource the data source whose resource binding is checked
     * @return a {@link DatabaseTransactionBinding} for {@code dataSource}
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    static DatabaseTransactionBinding of(DataSource dataSource) {
        Objects.requireNonNull(dataSource, "dataSource");
        return () -> TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.hasResource(dataSource);
    }
}
