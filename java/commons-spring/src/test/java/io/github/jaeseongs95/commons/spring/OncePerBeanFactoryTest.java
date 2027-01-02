// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class OncePerBeanFactoryTest {
    private static final String NAME = "example.resource";

    private static final class Resource implements AutoCloseable {
        private int closed;

        @Override
        public void close() {
            closed++;
        }
    }

    private static final class Refused extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    private final AtomicInteger calls = new AtomicInteger();

    private <T> Supplier<T> counting(Supplier<T> answer) {
        return () -> {
            calls.incrementAndGet();
            return answer.get();
        };
    }

    private static OncePerBeanFactory<Resource> of(DefaultListableBeanFactory beanFactory, Supplier<Resource> make) {
        return OncePerBeanFactory.of(beanFactory, NAME, Resource.class, Refused.class, make);
    }

    // TODO-CASE an object is made once per bean factory, handed to every later question and closed once when the bean factory destroys its singletons
    @Test
    void anObjectIsMadeOnceAndClosedOnce() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        Resource resource = new Resource();

        OncePerBeanFactory<Resource> first = of(beanFactory, counting(() -> resource));
        OncePerBeanFactory<Resource> second = of(beanFactory, counting(() -> resource));

        assertEquals(1, calls.get());
        assertTrue(first.made());
        assertSame(resource, first.require());
        assertSame(resource, second.require());
        assertEquals(0, resource.closed);

        beanFactory.destroySingletons();
        beanFactory.destroySingletons();

        assertEquals(1, resource.closed);
        assertFalse(beanFactory.containsSingleton(NAME), "the bean factory let go of the outcome");
    }

    // TODO-CASE a remembered failure is the outcome: it is not tried again and every question gets the same instance
    @Test
    void aRememberedFailureIsNotRetried() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        Refused refused = new Refused();
        Supplier<Resource> failing = counting(() -> {
            throw refused;
        });

        OncePerBeanFactory<Resource> first = of(beanFactory, failing);
        OncePerBeanFactory<Resource> second = of(beanFactory, failing);

        assertEquals(1, calls.get());
        assertFalse(first.made());
        assertSame(refused, assertThrows(Refused.class, first::require));
        assertSame(refused, assertThrows(Refused.class, second::require));
        beanFactory.destroySingletons();
    }

    // TODO-CASE a failure of another type is thrown to the asker and the next question tries again
    @Test
    void anotherFailureIsNotKept() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        IllegalArgumentException broken = new IllegalArgumentException("broken");

        assertSame(broken, assertThrows(IllegalArgumentException.class, () -> of(beanFactory, counting(() -> {
            throw broken;
        }))));
        Resource resource = new Resource();
        assertSame(resource, of(beanFactory, counting(() -> resource)).require());
        assertEquals(2, calls.get());
        beanFactory.destroySingletons();
        assertEquals(1, resource.closed);
    }

    // TODO-CASE every bean factory has its own attempt and closing one closes only its own object
    @Test
    void everyBeanFactoryHasItsOwnAttempt() {
        DefaultListableBeanFactory one = new DefaultListableBeanFactory();
        DefaultListableBeanFactory other = new DefaultListableBeanFactory();
        Resource first = new Resource();
        Resource second = new Resource();

        assertSame(first, of(one, () -> first).require());
        assertSame(second, of(other, () -> second).require());

        one.destroySingletons();
        assertEquals(1, first.closed);
        assertEquals(0, second.closed);
        other.destroySingletons();
        assertEquals(1, second.closed);
    }

    // TODO-CASE a name that holds something else is refused before anything is made
    @Test
    void aNameThatHoldsSomethingElseIsRefused() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton(NAME, "a text");

        assertThrows(IllegalStateException.class, () -> of(beanFactory, counting(Resource::new)));
        assertEquals(0, calls.get());
    }
}
