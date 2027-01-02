// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.springframework.mock.web.MockHttpSession;

import io.github.jaeseongs95.commons.test.Awaiting;

/**
 * A session that stops the first request that reads one attribute right after the read, so that a second request of the same session can be started between the read and what the first does with
 * it ({@link #inTurn}). It shows that code which takes a one-time attribute holds the lock of the session while it does.
 */
public final class HeldSession extends MockHttpSession {

    private final String attribute;
    private final Duration limit;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final CountDownLatch read = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    /**
     * A session that holds the first reader of an attribute.
     *
     * @param attribute name of the attribute
     * @param limit the longest that any step of {@link #inTurn} is waited for
     */
    public HeldSession(String attribute, Duration limit) {
        this.attribute = Objects.requireNonNull(attribute, "attribute");
        this.limit = Objects.requireNonNull(limit, "limit");
    }

    @Override
    public @Nullable Object getAttribute(String name) {
        Object value = super.getAttribute(name);
        if (attribute.equals(name) && stopped.compareAndSet(false, true)) {
            read.countDown();
            try {
                if (!release.await(limit.toNanos(), TimeUnit.NANOSECONDS)) {
                    throw new IllegalStateException("the first request was not released");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while the first request was held", interrupted);
            }
        }
        return value;
    }

    /**
     * Runs {@code first} until it has read the attribute, starts {@code second}, requires it to be blocked by the first, and lets the first go on.
     *
     * @param <T> what a request answers
     * @param first the request that is held
     * @param second the request that has to wait for it
     * @return what the two answered, the first one first
     * @throws AssertionError if the first does not read the attribute, or the second ends or does not block while the first is held
     * @throws Exception if a request fails or does not end within the limit
     */
    public <T> List<T> inTurn(Callable<T> first, Callable<T> second) throws Exception {
        FutureTask<T> one = new FutureTask<>(first);
        FutureTask<T> two = new FutureTask<>(second);
        Thread.ofPlatform().daemon().start(one);
        try {
            Awaiting.until(() -> read.getCount() == 0 || one.isDone(), limit, "the first request to read " + attribute);
            if (read.getCount() != 0) {
                one.get();
                throw new AssertionError("the first request ended without reading " + attribute);
            }
            Thread waiting = Thread.ofPlatform().daemon().start(two);
            Awaiting.until(() -> waiting.getState() == Thread.State.BLOCKED || two.isDone(), limit, "the second request to wait for the first");
            if (two.isDone()) {
                two.get();
                throw new AssertionError("the second request did not wait for the first");
            }
        } finally {
            release.countDown();
        }
        return List.of(one.get(limit.toNanos(), TimeUnit.NANOSECONDS), two.get(limit.toNanos(), TimeUnit.NANOSECONDS));
    }
}
