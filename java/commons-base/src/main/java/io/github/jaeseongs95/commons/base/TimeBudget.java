// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * The end of a time budget on a monotonic clock, such as the one of {@link System#nanoTime}: a call has one budget for the whole of it, and every wait of the call is cut to what is
 * left. Times are compared by their difference, as {@code System.nanoTime} asks, so the clock may start at any value and may wrap around. Immutable; safe to share among threads
 * when the clock is.
 */
public final class TimeBudget {
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final Duration LONGEST = Duration.ofNanos(Long.MAX_VALUE);
    /** Half of the range, so that the time since the start cannot carry a spent budget over to a large one that is left. */
    private static final Duration MOST_OVERSPENT = Duration.ofNanos(Long.MIN_VALUE / 2);

    /** {@link System#nanoTime} as a type of its own, not a method reference: a light client that starts once per call makes budgets. */
    private enum SystemClock implements LongSupplier {
        INSTANCE;

        @Override
        public long getAsLong() {
            return System.nanoTime();
        }
    }

    private final LongSupplier clock;
    private final long endNanos;
    private final boolean bounded;

    private TimeBudget(LongSupplier clock, long endNanos, boolean bounded) {
        this.clock = clock;
        this.endNanos = endNanos;
        this.bounded = bounded;
    }

    /**
     * The budget of {@code budget} from now on the clock of {@link System#nanoTime}.
     *
     * @param budget how long the budget lasts; zero or negative is a budget that is spent, and one longer than the clock can count (about 292 years) is cut to that
     * @return the budget
     */
    public static TimeBudget after(Duration budget) {
        return after(budget, SystemClock.INSTANCE);
    }

    /**
     * The budget of {@code budget} from now on {@code clock}.
     *
     * @param budget how long the budget lasts, as for {@link #after(Duration)}
     * @param clock a monotonic clock in nanoseconds
     * @return the budget
     */
    public static TimeBudget after(Duration budget, LongSupplier clock) {
        Objects.requireNonNull(clock, "clock");
        return from(clock.getAsLong(), budget, clock);
    }

    /**
     * The budget of {@code budget} from the moment {@code startNanos} on {@code clock}.
     *
     * @param startNanos a time that {@code clock} gave
     * @param budget how long the budget lasts, as for {@link #after(Duration)}
     * @param clock a monotonic clock in nanoseconds
     * @return the budget
     */
    public static TimeBudget from(long startNanos, Duration budget, LongSupplier clock) {
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(clock, "clock");
        return new TimeBudget(clock, startNanos + nanos(budget), true);
    }

    /**
     * No budget: every wait gets its own cap and the budget never passes.
     *
     * @return the unbounded budget
     */
    public static TimeBudget none() {
        return new TimeBudget(SystemClock.INSTANCE, 0L, false);
    }

    private static long nanos(Duration budget) {
        if (budget.compareTo(LONGEST) >= 0) {
            return Long.MAX_VALUE;
        }
        return budget.compareTo(MOST_OVERSPENT) <= 0 ? Long.MIN_VALUE / 2 : budget.toNanos();
    }

    /**
     * The whole milliseconds that are left, at most {@code cap}.
     *
     * @param cap the most to answer, in milliseconds
     * @return what is left, cut to {@code cap}; zero or less when the budget is spent
     */
    public long remainingMillis(long cap) {
        if (!bounded) {
            return cap;
        }
        return Math.min(cap, (endNanos - clock.getAsLong()) / NANOS_PER_MILLI);
    }

    /**
     * A wait of at most {@code capMillis} cut to what is left of the budget: how long it may last ({@link #remainingMillis}) and whether the budget, not the cap, set that length.
     * Read it once, before the wait: a wait that runs its whole length without what it waits for ran out of time exactly when {@link Wait#cutByBudget} is true. Reading the clock again
     * after the wait ({@link #passed}) cannot tell that, as the length is whole milliseconds rounded down and up to one millisecond of the budget can still be left when the wait ends.
     *
     * @param capMillis the cap of the wait itself, in milliseconds
     * @return the length of the wait and what set it
     */
    public Wait waitUpTo(long capMillis) {
        long millis = remainingMillis(capMillis);
        return new Wait(millis, millis < capMillis);
    }

    /**
     * Whether the budget is spent.
     *
     * @return {@code true} once the end is reached; never for {@link #none()}
     */
    public boolean passed() {
        return bounded && endNanos - clock.getAsLong() <= 0;
    }

    /**
     * The length of a wait and whether the budget cut it below its own cap ({@link #waitUpTo}).
     *
     * @param millis how long the wait may last; zero or less when the budget is spent
     * @param cutByBudget whether the budget, not the cap, set the length
     */
    public record Wait(long millis, boolean cutByBudget) {
    }
}
