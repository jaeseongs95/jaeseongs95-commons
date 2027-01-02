// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class AggregateInsertsTest {
    private record Sample() {
    }

    // TODO-CASE the inserts of a fragment are the inserts of the aggregate operations and return what they return
    @Test
    void insertsDelegateToTheInsertsOfJdbcAggregateOperations() {
        AtomicReference<Object> inserted = new AtomicReference<>();
        Sample stored = new Sample();
        JdbcAggregateOperations operations = (JdbcAggregateOperations) Proxy.newProxyInstance(
                JdbcAggregateOperations.class.getClassLoader(),
                new Class<?>[] {JdbcAggregateOperations.class},
                (_, method, args) -> {
                    if ("insert".equals(method.getName()) && args != null && args.length == 1) {
                        inserted.set(args[0]);
                        return stored;
                    }
                    if ("insertAll".equals(method.getName()) && args != null && args.length == 1) {
                        inserted.set(args[0]);
                        return List.of();
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        AggregateInserts<Sample> fragment = new AggregateInsertsImpl<>(operations);
        Sample aggregate = new Sample();

        assertSame(stored, fragment.insert(aggregate));
        assertSame(aggregate, inserted.get());
        List<Sample> several = List.of(aggregate, new Sample());
        fragment.insertAll(several);
        assertSame(several, inserted.get());
    }
}
