// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import org.checkerframework.checker.tainting.qual.Untainted;

/** Spells a query that locks the rows it reads, as the linked database product takes it. */
@FunctionalInterface
public interface RowLocks {
    /**
     * A query of one table whose rows stay locked for writing until the transaction ends. All arguments are fixed SQL.
     *
     * @param columns the fixed SQL projection list
     * @param table the fixed SQL table name
     * @param rest what follows the table: the {@code WHERE} clause and, when more than one row is read, the {@code ORDER BY} that gives the order of the locks
     * @return the row-locking {@code SELECT} SQL statement
     */
    @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest);
}
