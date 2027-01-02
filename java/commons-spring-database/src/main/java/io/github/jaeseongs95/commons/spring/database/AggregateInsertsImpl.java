// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import org.springframework.context.annotation.Lazy;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;

/** Found by its name by Spring Data. */
class AggregateInsertsImpl<T> implements AggregateInserts<T> {
    private final JdbcAggregateOperations aggregates;

    /** The operations need the dialect of the database, which is asked from its connection: they are made at the first insert, as the repositories are at their first use. */
    AggregateInsertsImpl(@Lazy JdbcAggregateOperations aggregates) {
        this.aggregates = aggregates;
    }

    @Override
    public void insertNew(T aggregate) {
        aggregates.insert(aggregate);
    }
}
