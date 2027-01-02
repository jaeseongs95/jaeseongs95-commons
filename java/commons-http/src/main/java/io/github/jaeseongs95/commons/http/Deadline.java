// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.TimeBudget;

/**
 * The one point in time by which a whole exchange must have ended, its headers and its body. The request timeout of an HTTP client covers the arrival of the headers only, or each
 * read alone, so a server that sends slowly would hold the reader for as long as it likes: {@link #remaining()} is the timeout of the next request, {@link #guard} ends the reading
 * of a body and {@link #onExpiry} ends anything else. A body can also be guarded against silence ({@link #guard(InputStream, Duration)}), with or without an end of the whole
 * ({@link #none()}).
 */
public final class Deadline {
    /** The longest time that is counted; a longer one counts as this. */
    private static final Duration LONGEST = Duration.ofDays(365);
    /** One thread that only hands each expired action to a virtual thread, so that a slow close holds no other deadline back. */
    private static final ScheduledThreadPoolExecutor TIMER = timer();
    private static final Scheduler ON_TIMER = on(TIMER);

    private final TimeBudget budget;
    /** Whether there is no end of the whole, so that nothing is due. */
    private final boolean endless;
    private final Scheduler scheduler;

    private Deadline(TimeBudget budget, boolean endless, Scheduler scheduler) {
        this.budget = budget;
        this.endless = endless;
        this.scheduler = scheduler;
    }

    /** Runs an action after a time, unless the watch it returns is closed before. */
    @FunctionalInterface
    interface Scheduler {
        Watch after(long delayNanos, Runnable action);
    }

    private static ScheduledThreadPoolExecutor timer() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> Thread.ofPlatform().daemon().name("deadline-timer").unstarted(runnable));
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    /** The scheduler that waits on {@code timer} and runs each due action on a virtual thread of its own. */
    static Scheduler on(ScheduledExecutorService timer) {
        return (delayNanos, action) -> {
            ScheduledFuture<?> task = timer.schedule(() -> Thread.ofVirtual().name("deadline-expiry").start(action), delayNanos, TimeUnit.NANOSECONDS);
            return () -> task.cancel(false);
        };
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
        return after(timeout, nanoTime, ON_TIMER);
    }

    /** {@link #after(Duration, LongSupplier)} whose due actions are run by {@code scheduler}. */
    static Deadline after(Duration timeout, LongSupplier nanoTime, Scheduler scheduler) {
        return new Deadline(TimeBudget.after(capped("timeout", timeout), nanoTime), false, scheduler);
    }

    /**
     * No end of the whole exchange: nothing is ever due, and a body is guarded only against silence ({@link #guard(InputStream, Duration)}).
     *
     * @return the deadline without an end
     */
    public static Deadline none() {
        return none(ON_TIMER);
    }

    /** {@link #none()} whose silences are watched by {@code scheduler}. */
    static Deadline none(Scheduler scheduler) {
        return new Deadline(TimeBudget.none(), true, scheduler);
    }

    private static Duration capped(String name, Duration time) {
        Objects.requireNonNull(time, name);
        if (time.isNegative() || time.isZero()) {
            throw new IllegalArgumentException(name + " must be positive: " + time);
        }
        return time.compareTo(LONGEST) > 0 ? LONGEST : time;
    }

    /**
     * The time that is left, always positive, for the timeout of a request, in whole milliseconds rounded up. A deadline without an end answers 365 days.
     *
     * @return the time left
     * @throws HttpTimeoutException when none is left
     */
    public Duration remaining() throws HttpTimeoutException {
        if (endless) {
            return LONGEST;
        }
        if (budget.passed()) {
            throw timedOut(null);
        }
        return Duration.ofMillis(millisLeft());
    }

    /** One more than the whole milliseconds left: what waits this long does not wake before the end. */
    private long millisLeft() {
        return budget.remainingMillis(LONGEST.toMillis()) + 1;
    }

    /**
     * Runs {@code action} once the time is up, on a thread of its own, unless the returned watch is closed before. Of a deadline without an end it is never run.
     *
     * @param action what ends the work that is still running, such as closing a stream or aborting a request
     * @return the watch; closing it leaves the action unrun
     */
    public Watch onExpiry(Runnable action) {
        Objects.requireNonNull(action, "action");
        if (endless) {
            return () -> { };
        }
        return scheduler.after(budget.passed() ? 0 : TimeUnit.MILLISECONDS.toNanos(millisLeft()), action);
    }

    /**
     * The body whose reads fail with {@link HttpTimeoutException} once the time is up, also a read that is waiting at that moment: the body is closed then. A read after the time is
     * never answered with the end of the body. An unchecked failure of the body is thrown as an {@link IOException}, and a read that fails while its thread is interrupted closes
     * the body and leaves the thread interrupted. Closing the returned stream closes the body and ends the watch.
     *
     * @param body the body to read
     * @return the guarded body
     */
    public InputStream guard(InputStream body) {
        return new GuardedBody(Objects.requireNonNull(body, "body"), null);
    }

    /**
     * {@link #guard(InputStream)} that also gives a body up that delivers nothing: a single {@code read} or {@code skip} that waits for {@code idle} closes the body and fails
     * with {@link SocketTimeoutException}, as does every read after it. Only the waiting of a read counts, not the time the reader takes between two reads.
     *
     * @param body the body to read
     * @param idle how long one read may wait; longer than 365 days counts as 365 days
     * @return the guarded body
     * @throws IllegalArgumentException when {@code idle} is zero or negative
     */
    public InputStream guard(InputStream body, Duration idle) {
        return new GuardedBody(Objects.requireNonNull(body, "body"), capped("idle", idle));
    }

    /** What {@link #onExpiry} returns: closed, the action is no longer due. */
    @FunctionalInterface
    public interface Watch extends AutoCloseable {
        @Override
        void close();
    }

    boolean passed() {
        return budget.passed();
    }

    static HttpTimeoutException timedOut(@Nullable Throwable cause) {
        HttpTimeoutException timeout = new HttpTimeoutException("the response did not end in time");
        if (cause != null) {
            timeout.initCause(cause);
        }
        return timeout;
    }

    private static SocketTimeoutException silent(Duration idle, @Nullable IOException failure) {
        SocketTimeoutException timeout = new SocketTimeoutException("no data for " + idle);
        timeout.initCause(new TimeoutException("no data for " + idle));
        if (failure != null) {
            timeout.addSuppressed(failure);
        }
        return timeout;
    }

    /** A step that takes bytes from the body and answers how many. */
    @FunctionalInterface
    private interface Taking {
        long take() throws IOException;
    }

    private final class GuardedBody extends FilterInputStream {
        private final @Nullable Duration idle;
        private final Watch watch;
        /** Held while the body is closed for its reader, which waits on it for the failure of that close. */
        private final Object closing = new Object();
        private volatile boolean silenced;
        private volatile @Nullable IOException abortFailure;

        GuardedBody(InputStream body, @Nullable Duration idle) {
            super(body);
            this.idle = idle;
            this.watch = onExpiry(this::abort);
        }

        private void abort() {
            synchronized (closing) {
                try {
                    in.close();
                } catch (IOException closeFailure) {
                    // kept for the reader, whose next read is the timeout
                    abortFailure = closeFailure;
                }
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
            Objects.checkFromIndexSize(offset, length, buffer.length);
            return (int) inTime(() -> in.read(buffer, offset, length));
        }

        @Override
        public long skip(long count) throws IOException {
            return inTime(() -> in.skip(count));
        }

        /** What {@code taking} took from the body, or the timeout when the time was up or the body was silent too long before it was done. */
        private long inTime(Taking taking) throws IOException {
            Duration quiet = idle;
            if (quiet != null && silenced) {
                throw withAbortFailure(silent(quiet, null));
            }
            // taken by whichever comes first: the end of this step or the end of its idle time
            AtomicBoolean settled = new AtomicBoolean();
            Watch silence = quiet == null ? null : scheduler.after(quiet.toNanos(), () -> {
                if (settled.compareAndSet(false, true)) {
                    silenced = true;
                    abort();
                }
            });
            long count = 0;
            IOException failure = null;
            try {
                count = taking.take();
            } catch (IOException thrown) {
                failure = thrown;
            } catch (RuntimeException unchecked) {
                failure = new IOException(unchecked);
            } finally {
                if (silence != null) {
                    silence.close();
                }
            }
            if (passed()) {
                throw withAbortFailure(timedOut(failure));
            }
            if (quiet != null && !settled.compareAndSet(false, true)) {
                silenced = true;
                throw withAbortFailure(silent(quiet, failure));
            }
            if (failure != null) {
                if (Thread.currentThread().isInterrupted()) {
                    abort();
                    IOException closeFailure = abortFailure;
                    if (closeFailure != null) {
                        failure.addSuppressed(closeFailure);
                    }
                }
                throw failure;
            }
            return count;
        }

        private <E extends IOException> E withAbortFailure(E timeout) {
            synchronized (closing) {
                IOException failure = abortFailure;
                if (failure != null) {
                    timeout.addSuppressed(failure);
                }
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
