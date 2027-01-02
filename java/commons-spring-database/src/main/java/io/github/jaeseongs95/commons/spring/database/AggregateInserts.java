// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

/**
 * The part of a repository that writes a new row whose key the application chose. Spring Data tells a new aggregate from a stored one by its key or version, and an aggregate with a key
 * and no version looks stored, so {@code save} would update it. Only a repository that extends this can insert this way, and it offers no change of a row.
 *
 * @param <T> the aggregate
 */
public interface AggregateInserts<T> {
    /**
     * The INSERT of the row; a row with its key there already is a duplicate key.
     *
     * @param aggregate the new aggregate to insert
     */
    void insertNew(T aggregate);
}
