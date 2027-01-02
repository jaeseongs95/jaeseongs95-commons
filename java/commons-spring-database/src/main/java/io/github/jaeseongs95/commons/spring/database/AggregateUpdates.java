// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

/**
 * The part of a repository that changes a stored row of an aggregate, for a repository that offers no {@code save}. The implementation is named in
 * {@code META-INF/spring.factories}, so a repository in any package finds it.
 *
 * @param <T> the aggregate
 */
public interface AggregateUpdates<T> {
    /**
     * The UPDATE of the row with the id of the aggregate. An aggregate with a version is written only over the row that has that version, and a row that is gone or has
     * another version is an {@link org.springframework.dao.OptimisticLockingFailureException}. Spring Data does not count the rows of an aggregate without a version: an
     * update of one whose row is not there writes nothing and does not fail ({@link #updateExisting} does).
     *
     * @param aggregate the changed aggregate
     * @return the aggregate as stored, with what the update filled in (the next version, audit fields); an immutable aggregate, such as a record, has them only here
     */
    T update(T aggregate);

    /**
     * {@link #update} that fails where there is no row to change, also for an aggregate without a version. It runs in the caller's transaction or in one of its own;
     * where the repositories are enabled without default transactions, the caller opens it.
     *
     * <p>An aggregate with a version is written as by {@link #update}. For one without a version the row is locked and looked up first, which are two statements more. Where a
     * transaction reads as of its first read (REPEATABLE READ of MariaDB and MySQL) and it has read before this call, a row that another transaction removed since that read
     * is still seen, and the update then writes nothing.
     *
     * @param aggregate the changed aggregate
     * @return the aggregate as stored
     * @throws org.springframework.dao.EmptyResultDataAccessException if the aggregate has no version and no row has its id
     * @throws org.springframework.dao.OptimisticLockingFailureException if the aggregate has a version and no row has its id and that version
     */
    T updateExisting(T aggregate);
}
