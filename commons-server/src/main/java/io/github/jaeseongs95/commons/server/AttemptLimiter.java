// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Counts attempts per key in a fixed window, in the memory of the one active instance. The number of keys is bounded, and when it is full a key that has no window yet is refused, so that
 * callers who make up keys cannot grow the memory.
 */
public final class AttemptLimiter {
    private static final int MOST_KEYS = 10_000;

    private record Window(Instant end, int count) {
    }

    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private final int allowed;
    private final Duration window;

    public AttemptLimiter(Clock clock, int allowed, Duration window) {
        this.clock = clock;
        this.allowed = allowed;
        this.window = window;
    }

    /** Whether the key has used up its window, without counting. */
    public synchronized boolean isExhausted(String key) {
        Window current = windows.get(key);
        return current != null && clock.instant().isBefore(current.end()) && current.count() >= allowed;
    }

    /** Counts one attempt of the key; false when the key has used up its window. */
    public synchronized boolean tryAcquire(String key) {
        Instant now = clock.instant();
        Window current = windows.get(key);
        if (current == null || !now.isBefore(current.end())) {
            if (current == null && windows.size() >= MOST_KEYS) {
                windows.values().removeIf(old -> !now.isBefore(old.end()));
                if (windows.size() >= MOST_KEYS) {
                    return false;
                }
            }
            windows.put(key, new Window(now.plus(window), 1));
            return true;
        }
        if (current.count() >= allowed) {
            return false;
        }
        windows.put(key, new Window(current.end(), current.count() + 1));
        return true;
    }
}
