// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import org.springframework.context.annotation.Lazy;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;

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
}
