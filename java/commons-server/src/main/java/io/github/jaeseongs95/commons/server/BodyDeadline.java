// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.extern.slf4j.Slf4j;

import io.github.jaeseongs95.commons.base.SafeFailure;

/**
 * The time a reader of a response body gives it: when it passes, the stream is closed, which is what ends a read that waits for bytes that do not come. A stream that was closed can
 * fail the read or answer the end of the body, so what was read counts only when {@link #passed()} is false after it.
 */
@Slf4j
public final class BodyDeadline implements AutoCloseable {
    private static final int ACTIVE = 0;
    private static final int CLOSED = 1;
    private static final int EXPIRED = 2;

    private static final ScheduledThreadPoolExecutor TIMER = createTimer();

    private final AtomicInteger state = new AtomicInteger(ACTIVE);
    private final ScheduledFuture<?> task;

    private static ScheduledThreadPoolExecutor createTimer() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                runnable -> Thread.ofPlatform().daemon().name("body-deadline-timer").unstarted(runnable));
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    /**
     * Starts the deadline timer for {@code body}.
     *
     * @param body the stream that is closed when the time passes
     * @param time how long the reading may take; must not be negative
     * @throws NullPointerException when {@code body} or {@code time} is null
     * @throws IllegalArgumentException when {@code time} is negative
     */
    public BodyDeadline(InputStream body, Duration time) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(time, "time");
        if (time.isNegative()) {
            throw new IllegalArgumentException("Body deadline is not negative: " + time);
        }
        long delayNanos = TimeUnit.NANOSECONDS.convert(time);
        this.task = TIMER.schedule(() -> expire(body), delayNanos, TimeUnit.NANOSECONDS);
    }

    private void expire(InputStream body) {
        if (state.compareAndSet(ACTIVE, EXPIRED)) {
            Thread.ofVirtual().name("body-deadline-close").start(() -> closeBody(body));
        }
    }

    private static void closeBody(InputStream body) {
        try {
            body.close();
        } catch (IOException notClosed) {
            LOG.warn("The body of a late answer could not be closed", SafeFailure.capture(notClosed));
        }
    }

    /**
     * Whether the time passed before the reading ended.
     *
     * @return {@code true} if the deadline expired before {@link #close()}
     */
    public boolean passed() {
        return state.get() == EXPIRED;
    }

    /** The reading ended: the time is no longer kept. */
    @Override
    public void close() {
        if (state.compareAndSet(ACTIVE, CLOSED)) {
            task.cancel(false);
        }
    }
}
