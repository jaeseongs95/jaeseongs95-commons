// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

/**
 * The one deadline of the stop of a program that runs processes. The stop is made of several waits in several components (one that ends the
 * programs and their output, one that records the ones that ended); each of them waiting for a time of its own would add up, and whoever asked for the stop gives
 * up after a fixed time. So they share this: the first of them that begins to stop {@link #arm() arms} it, which fixes the moment the stop must be over, and every wait is for what is
 * {@link #remaining() left} of it (nothing, once it has passed). A new start {@link #reset() clears} it for the next stop.
 *
 * <p>It is a plain object that the components of the stop are given: what starts the programs need not know of it. The time is the monotonic one of the machine ({@link System#nanoTime()}), not a date.
 */
public final class StopDeadline {
    private final Duration total;
    /** The moment ({@link System#nanoTime()}) the stop must be over; null while no stop has begun. */
    private final AtomicReference<@Nullable Long> moment = new AtomicReference<>();

    /**
     * Creates a stop deadline with the given total budget.
     *
     * @param total how long a stop may take from the time it is armed; must not be negative
     * @throws NullPointerException when {@code total} is null
     * @throws IllegalArgumentException when {@code total} is negative
     */
    public StopDeadline(Duration total) {
        Objects.requireNonNull(total, "total");
        if (total.isNegative()) {
            throw new IllegalArgumentException("The deadline of a stop is not negative: " + total);
        }
        this.total = total;
    }

    /** Fixes the moment the stop must be over, unless another has: the first call after {@link #reset()} fixes it and the ones after it change nothing. */
    public void arm() {
        moment.compareAndSet(null, System.nanoTime() + TimeUnit.NANOSECONDS.convert(total));
    }

    /** Forgets the moment: the next {@link #arm()} fixes a new one. */
    public void reset() {
        moment.set(null);
    }

    /**
     * What is left until the stop must be over; the whole deadline while it has not been armed, and zero once it has passed.
     *
     * @return the remaining stop duration
     */
    public Duration remaining() {
        Long fixed = moment.get();
        if (fixed == null) {
            return total;
        }
        long left = fixed - System.nanoTime();
        return left <= 0 ? Duration.ZERO : Duration.ofNanos(left);
    }

    /**
     * The time a wait that usually takes {@code usual} may take now: {@code usual} when no stop is going on (the waits of the programs that end on their own are not changed by a
     * deadline of the stop), and not more than what is left of the deadline when one is.
     *
     * @param usual the normal wait duration; must not be negative
     * @return {@code usual} when unarmed, or the minimum of {@code usual} and the remaining stop duration when armed
     * @throws NullPointerException when {@code usual} is null
     * @throws IllegalArgumentException when {@code usual} is negative
     */
    public Duration limit(Duration usual) {
        Objects.requireNonNull(usual, "usual");
        if (usual.isNegative()) {
            throw new IllegalArgumentException("The usual wait is not negative: " + usual);
        }
        Long fixed = moment.get();
        if (fixed == null) {
            return usual;
        }
        long leftNanos = fixed - System.nanoTime();
        Duration left = leftNanos <= 0 ? Duration.ZERO : Duration.ofNanos(leftNanos);
        return left.compareTo(usual) < 0 ? left : usual;
    }
}
