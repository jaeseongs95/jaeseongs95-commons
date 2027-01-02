// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Counts attempts per key in a fixed window, in the memory of the one active instance, and refuses past the number allowed. The number of keys is bounded by {@code maxKeys}, and when it is
 * full a key that has no window yet is refused, so that callers who make up keys cannot grow the memory. Where a check must never refuse, use {@link DelayBudget}.
 *
 * <p>Time is read from a monotonic source, never from the wall clock, so a change of the system time cannot end or extend a window. Ends are compared by their difference, as
 * {@link System#nanoTime} asks.
 */
public final class AttemptLimiter {
    private record Window(long end, int count) {
    }

    /** Insertion-ordered: every new or reset window has the same length on a monotonic time, so the entries that expire first stay at the head. */
    private final Map<String, Window> windows = new LinkedHashMap<>();
    private final LongSupplier nanos;
    private final int allowed;
    private final long window;
    private final int maxKeys;

    /**
     * Creates a fixed-window per-key attempt limiter.
     *
     * @param nanos the monotonic time in nanoseconds, {@code System::nanoTime} in a server
     * @param allowed maximum attempts allowed per key within each window; must be at least 1
     * @param window duration of each fixed window; must be strictly positive and fit in nanoseconds in a {@code long}
     * @param maxKeys maximum number of concurrently tracked keys; must be at least 1
     * @throws NullPointerException when {@code nanos} or {@code window} is null
     * @throws IllegalArgumentException when {@code allowed < 1}, {@code window} is zero, negative or too long, or {@code maxKeys < 1}
     */
    public AttemptLimiter(LongSupplier nanos, int allowed, Duration window, int maxKeys) {
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.window = Windows.nanos(allowed, window);
        if (maxKeys < 1) {
            throw new IllegalArgumentException("maxKeys must be at least 1: " + maxKeys);
        }
        this.allowed = allowed;
        this.maxKeys = maxKeys;
    }

    /**
     * Whether the key has used up its window, without counting.
     *
     * @param key the bucket key
     * @return {@code true} if {@code key} has an active window with at least {@code allowed} attempts
     * @throws NullPointerException when {@code key} is null
     */
    public synchronized boolean isExhausted(String key) {
        Objects.requireNonNull(key, "key");
        Window current = windows.get(key);
        return current != null && current.end() - nanos.getAsLong() > 0 && current.count() >= allowed;
    }

    /**
     * Counts one attempt of the key; false when the key has used up its window or the key table is full.
     *
     * @param key the bucket key
     * @return {@code true} if the attempt was admitted
     * @throws NullPointerException when {@code key} is null
     */
    public synchronized boolean tryAcquire(String key) {
        Objects.requireNonNull(key, "key");
        long now = nanos.getAsLong();
        Window current = windows.get(key);
        if (current == null || current.end() - now <= 0) {
            if (current == null && windows.size() >= maxKeys) {
                evictOneExpiredHead(now);
                if (windows.size() >= maxKeys) {
                    return false;
                }
            } else if (current != null) {
                // Re-insert at the tail so insertion order continues to reflect expiration order.
                windows.remove(key);
            }
            windows.put(key, new Window(now + window, 1));
            return true;
        }
        if (current.count() >= allowed) {
            return false;
        }
        windows.put(key, new Window(current.end(), current.count() + 1));
        return true;
    }

    /** Evicts at most one expired head entry, enough to admit one new key in constant time without a latency spike when many expire at once. */
    private void evictOneExpiredHead(long now) {
        Iterator<Window> iterator = windows.values().iterator();
        if (iterator.hasNext() && iterator.next().end() - now <= 0) {
            iterator.remove();
        }
    }
}
