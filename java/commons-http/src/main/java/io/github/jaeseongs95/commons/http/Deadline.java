// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;

/**
 * The one point in time by which a whole exchange must have ended, its headers and its body. The request timeout of an HTTP client covers the arrival of the headers only, or each
 * read alone, so a server that sends slowly would hold the reader for as long as it likes: {@link #remaining()} is the timeout of the next request, {@link #guard} ends the reading
 * of a body and {@link #onExpiry} ends anything else.
 */
public final class Deadline {
    /** The longest time that is counted; a longer one would overflow the arithmetic of {@link System#nanoTime()}. */
    private static final Duration LONGEST = Duration.ofDays(365);
    /** One thread that only hands each expired action to a virtual thread, so that a slow close holds no other deadline back. */
    private static final ScheduledThreadPoolExecutor TIMER = timer();

    private final LongSupplier nanoTime;
    private final long startedAt;
    private final long allowedNanos;

    private Deadline(long allowedNanos, LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
        this.startedAt = nanoTime.getAsLong();
        this.allowedNanos = allowedNanos;
    }

    private static ScheduledThreadPoolExecutor timer() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> Thread.ofPlatform().daemon().name("deadline-timer").unstarted(runnable));
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    /**
     * The deadline that ends {@code timeout} from now. A time longer than 365 days counts as 365 days.
     *
     * @param timeout how long the exchange may take
     * @return the deadline
     * @throws IllegalArgumentException when {@code timeout} is zero or negative
     */
    public static Deadline after(Duration timeout) {
        return after(timeout, System::nanoTime);
    }

    /** {@link #after(Duration)} with the time told by {@code nanoTime}, which counts as {@link System#nanoTime()} does. */
    static Deadline after(Duration timeout, LongSupplier nanoTime) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
        return new Deadline((timeout.compareTo(LONGEST) > 0 ? LONGEST : timeout).toNanos(), nanoTime);
    }

    /**
     * The time that is left, always positive, for the timeout of a request.
     *
     * @return the time left
     * @throws HttpTimeoutException when none is left
     */
    public Duration remaining() throws HttpTimeoutException {
        long left = remainingNanos();
        if (left <= 0) {
            throw timedOut(null);
        }
        return Duration.ofNanos(left);
    }

    /**
     * Runs {@code action} once the time is up, on a thread of its own, unless the returned watch is closed before.
     *
     * @param action what ends the work that is still running, such as closing a stream or aborting a request
     * @return the watch; closing it leaves the action unrun
     */
    public Watch onExpiry(Runnable action) {
        Objects.requireNonNull(action, "action");
        ScheduledFuture<?> task = TIMER.schedule(() -> Thread.ofVirtual().name("deadline-expiry").start(action), Math.max(0, remainingNanos()), TimeUnit.NANOSECONDS);
        return () -> task.cancel(false);
    }

    /**
     * The body whose reads fail with {@link HttpTimeoutException} once the time is up, also a read that is waiting at that moment: the body is closed then. A read after the time is
     * never answered with the end of the body. Closing the returned stream closes the body and ends the watch.
     *
     * @param body the body to read
     * @return the guarded body
     */
    public InputStream guard(InputStream body) {
        return new GuardedBody(Objects.requireNonNull(body, "body"));
    }

    /** What {@link #onExpiry} returns: closed, the action is no longer due. */
    @FunctionalInterface
    public interface Watch extends AutoCloseable {
        @Override
        void close();
    }

    boolean passed() {
        return remainingNanos() <= 0;
    }

    private long remainingNanos() {
        return allowedNanos - (nanoTime.getAsLong() - startedAt);
    }

    static HttpTimeoutException timedOut(@Nullable Throwable cause) {
        HttpTimeoutException timeout = new HttpTimeoutException("the response did not end in time");
        if (cause != null) {
            timeout.initCause(cause);
        }
        return timeout;
    }

    /** A step that takes bytes from the body and answers how many. */
    @FunctionalInterface
    private interface Taking {
        long take() throws IOException;
    }

    private final class GuardedBody extends FilterInputStream {
        private final Watch watch;
        private volatile @Nullable IOException abortFailure;

        GuardedBody(InputStream body) {
            super(body);
            this.watch = onExpiry(this::abort);
        }

        private void abort() {
            try {
                in.close();
            } catch (IOException closeFailure) {
                // kept for the reader, whose next read is the timeout
                abortFailure = closeFailure;
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return (int) inTime(() -> in.read(buffer, offset, length));
        }

        @Override
        public long skip(long count) throws IOException {
            return inTime(() -> in.skip(count));
        }

        /** What {@code taking} took from the body, or the timeout when the time was up before it was done. */
        private long inTime(Taking taking) throws IOException {
            long count;
            try {
                count = taking.take();
            } catch (IOException failure) {
                if (passed()) {
                    throw withAbortFailure(timedOut(failure));
                }
                throw failure;
            }
            if (passed()) {
                throw withAbortFailure(timedOut(null));
            }
            return count;
        }

        private HttpTimeoutException withAbortFailure(HttpTimeoutException timeout) {
            IOException failure = abortFailure;
            if (failure != null) {
                timeout.addSuppressed(failure);
            }
            return timeout;
        }

        @Override
        public void close() throws IOException {
            watch.close();
            in.close();
        }
    }
}
