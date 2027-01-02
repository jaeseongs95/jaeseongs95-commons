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
     * update of one whose row is not there writes nothing and does not fail.
     *
     * @param aggregate the changed aggregate
     * @return the aggregate as stored, with what the update filled in (the next version, audit fields); an immutable aggregate, such as a record, has them only here
     */
    T update(T aggregate);
}
