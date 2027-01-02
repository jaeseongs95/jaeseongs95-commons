// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * A budget of checks of all callers together that delays and never refuses: up to {@code allowed} checks within a window are made at once, every one beyond it is to wait {@code delay} first
 * and is then made, so the right credential always gets through. A lock that wrong credentials can trigger would keep the owner out too; where a caller may be refused, use
 * {@link AttemptLimiter}.
 *
 * <p>A check is counted when it is admitted, in one atomic step with the decision about the delay, so checks that run together cannot overshoot the budget. A success gives its count back, to
 * the window it was counted in only, once. A window starts with its first check; when none is left counted, because every one was given back or none was made yet, the next check starts a new
 * window, so that successes just before an end do not let twice the budget pass without a delay. Time is read from
 * a monotonic source, never from the wall clock; ends are compared by their difference, as {@link System#nanoTime} asks.
 *
 * <p>The waiting is the caller's: this class only says how long.
 */
public final class DelayBudget {
    /** What one admitted check is. */
    public interface Admission {
        /**
         * How long to wait before the check is made.
         *
         * @return zero while the budget lasts, else the delay
         */
        Duration delay();

        /** The check succeeded: its count is given back, unless a new window has started since or it was given back already. */
        void succeeded();
    }

    /** The checks counted in the current window, numbered so that a success finds its own window again. */
    private record Budget(long window, int used, long end) {
    }

    private final AtomicReference<Budget> budget = new AtomicReference<>(new Budget(0, 0, 0));
    private final LongSupplier nanos;
    private final int allowed;
    private final long window;
    private final Duration delay;

    /**
     * Creates a budget.
     *
     * @param nanos the monotonic time in nanoseconds, {@code System::nanoTime} in a server
     * @param allowed the checks within a window that are not delayed; at least 1
     * @param window the length of a window, from its first counted check; strictly positive and fit in nanoseconds in a {@code long}
     * @param delay the wait of a check beyond the budget; not negative
     * @throws NullPointerException when an argument is null
     * @throws IllegalArgumentException when a value is outside its range
     */
    public DelayBudget(LongSupplier nanos, int allowed, Duration window, Duration delay) {
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.window = Windows.nanos(allowed, window);
        this.delay = Objects.requireNonNull(delay, "delay");
        if (delay.isNegative()) {
            throw new IllegalArgumentException("delay must not be negative: " + delay);
        }
        this.allowed = allowed;
    }

    /**
     * Counts a check.
     *
     * @return what the check is to wait, and the way to give its count back
     */
    public Admission admit() {
        long now = nanos.getAsLong();
        Budget counted = budget.updateAndGet(current -> current.used() == 0 || current.end() - now <= 0
                ? new Budget(current.window() + 1, 1, now + window)
                : new Budget(current.window(), current.used() + 1, current.end()));
        Duration wait = counted.used() > allowed ? delay : Duration.ZERO;
        AtomicBoolean given = new AtomicBoolean();
        return new Admission() {
            @Override
            public Duration delay() {
                return wait;
            }

            @Override
            public void succeeded() {
                if (given.compareAndSet(false, true)) {
                    budget.updateAndGet(current -> current.window() == counted.window() && current.used() > 0
                            ? new Budget(current.window(), current.used() - 1, current.end())
                            : current);
                }
            }
        };
    }
}
