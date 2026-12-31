// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Counts attempts per key in a fixed window, in the memory of the one active instance. The number of keys is bounded by {@code maxKeys}, and when it is full a key that has no window yet is refused, so that
 * callers who make up keys cannot grow the memory.
 */
public final class AttemptLimiter {
    private record Window(Instant end, int count) {
    }

    /** Insertion-ordered map: every new or reset window shares the same fixed {@link #window} duration under monotonic clamped timestamps, so earliest-expiring entries stay at the head. */
    private final Map<String, Window> windows = new LinkedHashMap<>();
    private final Clock clock;
    private final int allowed;
    private final Duration window;
    private final int maxKeys;
    /** Highest observed clock instant, keeping expiration order monotonic even if wall-clock time steps backward. */
    private Instant highWater = Instant.MIN;

    /**
     * Creates a fixed-window per-key attempt limiter.
     *
     * @param clock the clock used to evaluate window boundaries
     * @param allowed maximum attempts allowed per key within each window; must be at least 1
     * @param window duration of each fixed window; must be strictly positive
     * @param maxKeys maximum number of concurrently tracked keys; must be at least 1
     * @throws NullPointerException when {@code clock} or {@code window} is null
     * @throws IllegalArgumentException when {@code allowed < 1}, {@code window} is zero or negative, or {@code maxKeys < 1}
     */
    public AttemptLimiter(Clock clock, int allowed, Duration window, int maxKeys) {
        this.clock = Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(window, "window");
        if (allowed < 1) {
            throw new IllegalArgumentException("allowed must be at least 1: " + allowed);
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be strictly positive: " + window);
        }
        if (maxKeys < 1) {
            throw new IllegalArgumentException("maxKeys must be at least 1: " + maxKeys);
        }
        this.allowed = allowed;
        this.window = window;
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
        return current != null && monotonicNow().isBefore(current.end()) && current.count() >= allowed;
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
        Instant now = monotonicNow();
        Window current = windows.get(key);
        if (current == null || !now.isBefore(current.end())) {
            Instant nextEnd = now.plus(window);
            if (current == null && windows.size() >= maxKeys) {
                evictOneExpiredHead(now);
                if (windows.size() >= maxKeys) {
                    return false;
                }
            } else if (current != null) {
                // Re-insert at the tail so insertion order continues to reflect expiration order.
                windows.remove(key);
            }
            windows.put(key, new Window(nextEnd, 1));
            return true;
        }
        if (current.count() >= allowed) {
            return false;
        }
        windows.put(key, new Window(current.end(), current.count() + 1));
        return true;
    }

    private Instant monotonicNow() {
        Instant sample = clock.instant();
        if (sample.isAfter(highWater)) {
            highWater = sample;
        }
        return highWater;
    }

    /** Number of currently tracked keys (for white-box verification within the package). */
    synchronized int trackedKeys() {
        return windows.size();
    }

    /** Evicts at most one expired head entry — enough to admit one new key in O(1) without a latency spike during mass expiry. */
    private void evictOneExpiredHead(Instant now) {
        Iterator<Map.Entry<String, Window>> iterator = windows.entrySet().iterator();
        if (iterator.hasNext() && !now.isBefore(iterator.next().getValue().end())) {
            iterator.remove();
        }
    }
}
