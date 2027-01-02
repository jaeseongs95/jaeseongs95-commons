// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * A clock that a test moves, and the monotonic ticker next to it. {@link #advance} moves both, as time does; {@link #jumpWallClock} and {@link #set} move only the wall clock, as
 * somebody setting the system time would. Neither moves by itself. The clock starts in UTC; {@link #withZone} answers a view of the same time in another zone.
 */
public final class MutableClock extends Clock {
    /** The time shared by a clock and its views in other zones. */
    private static final class Time {
        private final AtomicReference<Instant> now;
        private final AtomicLong nanos = new AtomicLong();

        private Time(Instant start) {
            now = new AtomicReference<>(start);
        }
    }

    private final Time time;
    private final ZoneId zone;

    /**
     * A clock that stands at {@code start}; its ticker starts at zero.
     *
     * @param start the first instant
     */
    public MutableClock(Instant start) {
        this(new Time(Objects.requireNonNull(start, "start")), ZoneOffset.UTC);
    }

    private MutableClock(Time time, ZoneId zone) {
        this.time = time;
        this.zone = zone;
    }

    /**
     * Time passes: the clock and the ticker move on by the same amount.
     *
     * @param by how much
     */
    public void advance(Duration by) {
        time.now.updateAndGet(current -> current.plus(by));
        time.nanos.addAndGet(by.toNanos());
    }

    /**
     * The system time is set to {@code instant}: only the wall clock moves.
     *
     * @param instant the new time
     */
    public void set(Instant instant) {
        time.now.set(Objects.requireNonNull(instant, "instant"));
    }

    /**
     * The system time is shifted: only the wall clock moves.
     *
     * @param by how much, possibly negative
     */
    public void jumpWallClock(Duration by) {
        time.now.updateAndGet(current -> current.plus(by));
    }

    /**
     * The monotonic time source in nanoseconds that moves with {@link #advance} only.
     *
     * @return the ticker
     */
    public LongSupplier ticker() {
        return time.nanos::get;
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId other) {
        return new MutableClock(time, Objects.requireNonNull(other, "zone"));
    }

    @Override
    public Instant instant() {
        return time.now.get();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MutableClock clock && clock.time == time && clock.zone.equals(zone);
    }

    @Override
    public int hashCode() {
        return Objects.hash(System.identityHashCode(time), zone);
    }
}
