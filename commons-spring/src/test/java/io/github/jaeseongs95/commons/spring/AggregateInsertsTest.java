// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;

class AggregateInsertsTest {
    private record Sample(String id) {
    }

    @Test
    void insertNewDelegatesToJdbcAggregateOperationsInsert() {
        AtomicReference<Object> inserted = new AtomicReference<>();
        JdbcAggregateOperations operations = (JdbcAggregateOperations) Proxy.newProxyInstance(
                JdbcAggregateOperations.class.getClassLoader(),
                new Class<?>[] {JdbcAggregateOperations.class},
                (_, method, args) -> {
                    if ("insert".equals(method.getName()) && args != null && args.length == 1) {
                        inserted.set(args[0]);
                        return args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        AggregateInserts<Sample> fragment = new AggregateInsertsImpl<>(operations);
        Sample aggregate = new Sample("id-1");
        fragment.insertNew(aggregate);

        assertSame(aggregate, inserted.get());
    }
}
