// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import org.springframework.context.annotation.Lazy;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.sql.LockMode;
import org.springframework.transaction.annotation.Transactional;

/** Found by its name by Spring Data ({@code META-INF/spring.factories}). */
class AggregateUpdatesImpl<T> implements AggregateUpdates<T> {
    private final JdbcAggregateOperations aggregates;

    /** As in {@code AggregateInsertsImpl}: the operations are made at the first use. */
    AggregateUpdatesImpl(@Lazy JdbcAggregateOperations aggregates) {
        this.aggregates = aggregates;
    }

    @Override
    public T update(T aggregate) {
        return aggregates.update(aggregate);
    }

    @Override
    @Transactional
    public T updateExisting(T aggregate) {
        var entity = aggregates.getConverter().getMappingContext().getRequiredPersistentEntity(aggregate.getClass());
        if (!entity.hasVersionProperty()) {
            requireRow(entity.getIdentifierAccessor(aggregate).getRequiredIdentifier(), aggregate.getClass());
        }
        return aggregates.update(aggregate);
    }

    /** The lock holds the row until the transaction ends, so that nothing removes it between the look up and the update. */
    private <S> void requireRow(Object id, Class<S> type) {
        aggregates.getDataAccessStrategy().acquireLockById(id, LockMode.PESSIMISTIC_WRITE, type);
        if (!aggregates.existsById(id, type)) {
            throw new EmptyResultDataAccessException("No row of " + type.getSimpleName() + " has the id " + id, 1);
        }
    }
}
