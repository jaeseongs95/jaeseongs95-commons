// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class AggregateUpdatesTest {
    private record Sample() {
    }

    // TODO-CASE an update of the fragment is the update of the aggregate operations
    @Test
    void anUpdateDelegatesToTheUpdateOfJdbcAggregateOperations() {
        AtomicReference<Object> updated = new AtomicReference<>();
        Sample stored = new Sample();
        JdbcAggregateOperations operations = (JdbcAggregateOperations) Proxy.newProxyInstance(
                JdbcAggregateOperations.class.getClassLoader(),
                new Class<?>[] {JdbcAggregateOperations.class},
                (_, method, args) -> {
                    if ("update".equals(method.getName()) && args != null && args.length == 1) {
                        updated.set(args[0]);
                        return stored;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        AggregateUpdates<Sample> fragment = new AggregateUpdatesImpl<>(operations);
        Sample aggregate = new Sample();

        assertSame(stored, fragment.update(aggregate));
        assertSame(aggregate, updated.get());
    }
}
