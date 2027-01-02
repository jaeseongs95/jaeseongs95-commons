// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;

/**
 * The one attempt of a bean factory to make a closeable object, and its outcome: the object or the failure to make it. The first that asks under a name makes the attempt,
 * and every later question of the same bean factory gets the same outcome. It is for what has to be there before the beans are, such as what a condition of a bean asks
 * about: a condition is made anew for every evaluation, and an application or a test may make many contexts in one JVM, so the outcome belongs to the bean factory that
 * asked and ends with it.
 *
 * <p>The outcome is a singleton of the bean factory and owns the object: the bean factory closes it once, when it destroys its singletons (the context is closed, or its
 * refresh failed). Nothing else closes it, so a bean that hands the object out declares no destroy method of its own. The look-up and the registration take no lock: a
 * context is refreshed by one thread, and this is not for threads that ask at the same time.
 *
 * @param <T> the object
 */
public final class OncePerBeanFactory<T extends AutoCloseable> {
    private record Outcome(@Nullable AutoCloseable made, @Nullable RuntimeException failure) implements DisposableBean {
        boolean succeeded() {
            return made != null;
        }

        boolean fits(Class<?> type) {
            return made == null || type.isInstance(made);
        }

        @Override
        public void destroy() throws Exception {
            if (made != null) {
                made.close();
            }
        }
    }

    private final Outcome outcome;
    private final Class<T> type;

    private OncePerBeanFactory(Outcome outcome, Class<T> type) {
        this.outcome = outcome;
        this.type = type;
    }

    /**
     * The outcome of this bean factory under the name: the one that is there, or else the outcome of {@code make}, which is then kept.
     *
     * @param <T> the object
     * @param beanFactory the bean factory that keeps the outcome and closes the object
     * @param name the name of the outcome among the singletons of the bean factory
     * @param type the type of the object
     * @param remembered the failures that are the outcome of the attempt; any other failure of {@code make} is thrown and the next question tries again
     * @param make makes the object
     * @return the outcome
     * @throws IllegalStateException when the bean factory cannot destroy what it holds (the bean factory of every Spring application context can), or holds something
     *         else under the name
     */
    public static <T extends AutoCloseable> OncePerBeanFactory<T> of(ConfigurableListableBeanFactory beanFactory, String name, Class<T> type,
            Class<? extends RuntimeException> remembered, Supplier<? extends T> make) {
        Object kept = beanFactory.getSingleton(name);
        if (kept == null) {
            if (!(beanFactory instanceof DefaultSingletonBeanRegistry registry)) {
                throw new IllegalStateException("the bean factory " + beanFactory.getClass().getName() + " cannot close what it holds");
            }
            Outcome attempt;
            try {
                attempt = new Outcome(make.get(), null);
            } catch (RuntimeException e) {
                if (!remembered.isInstance(e)) {
                    throw e;
                }
                attempt = new Outcome(null, e);
            }
            beanFactory.registerSingleton(name, attempt);
            // a singleton that is registered from outside gets no destruction of its own
            registry.registerDisposableBean(name, attempt);
            kept = attempt;
        }
        if (!(kept instanceof Outcome outcome) || !outcome.fits(type)) {
            throw new IllegalStateException("the bean factory holds something else under the name " + name);
        }
        return new OncePerBeanFactory<>(outcome, type);
    }

    /**
     * Whether the object was made.
     *
     * @return {@code false} when the attempt failed
     */
    public boolean made() {
        return outcome.succeeded();
    }

    /**
     * The object, which the bean factory owns: the caller does not close it.
     *
     * @return the object
     * @throws RuntimeException the failure of the one attempt, the same instance every time
     */
    public T require() {
        RuntimeException failure = outcome.failure();
        if (failure != null) {
            throw failure;
        }
        return type.cast(outcome.made());
    }
}
