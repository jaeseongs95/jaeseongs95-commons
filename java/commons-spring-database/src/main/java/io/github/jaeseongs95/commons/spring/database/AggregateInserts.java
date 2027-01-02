// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.util.List;

/**
 * The part of a repository that writes new rows whose keys the application chose. Spring Data tells a new aggregate from a stored one by its key or version, and an aggregate with a key
 * and no version looks stored, so {@code save} would update it. Only a repository that extends this can insert this way, and it offers no change of a row. The implementation is
 * named in {@code META-INF/spring.factories}, so a repository in any package finds it.
 *
 * @param <T> the aggregate
 */
public interface AggregateInserts<T> {
    /**
     * The INSERT of the row; a row with its key there already is a duplicate key.
     *
     * @param aggregate the new aggregate to insert
     * @return the aggregate as stored, with what the insert filled in (a generated key, a version, audit fields); an immutable aggregate, such as a record, has them only here
     */
    T insert(T aggregate);

    /**
     * The INSERTs of the rows in their order, sent together where the store can batch them.
     *
     * @param aggregates the new aggregates to insert
     */
    void insertAll(List<T> aggregates);
}
