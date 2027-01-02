// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Limits how many operations of a key succeed within a sliding window, in the memory of the one active instance. Only a success counts: an operation holds a place while it runs and gives
 * it back unless it is marked as succeeded, so that failures do not use up the limit. One operation of a key holds at most one place, however many calls present it at once. Where every
 * attempt is to count, use {@link AttemptLimiter}.
 *
 * <p>Every read and change, and the instant it is made at, happens under one lock, so neither the limit of a key nor the number of tracked keys is exceeded. Nothing under the lock waits.
 * Time is read from a monotonic source, never from the wall clock; instants are compared by their difference, as {@link System#nanoTime} asks.
 *
 * <p>The number of keys is bounded by {@code maxKeys}. When the table is full, a new key takes the place of the key whose last success is the oldest, if that key uses nothing of its limit
 * any more, else it is refused; a key in use keeps what it used. The refusal of a new key therefore ends within one window.
 */
public final class SuccessLimiter {
    /** What {@link #enter} answers. */
    public sealed interface Entry permits Granted, Duplicate, Limited {
    }

    /** The same operation of the key holds a place right now. */
    public record Duplicate() implements Entry {
    }

    /** The key has used up its limit, or the table of keys is full. */
    public record Limited() implements Entry {
    }

    /** The successes of a key within the window, oldest first, and the operations that run now. */
    private static final class Usage {
        private final Deque<Long> succeeded = new ArrayDeque<>();
        private final Set<String> running = new HashSet<>();

        private void forgetExpired(long now, long window) {
            while (!succeeded.isEmpty() && now - succeeded.getFirst() >= window) {
                succeeded.removeFirst();
            }
        }

        private int size() {
            return succeeded.size() + running.size();
        }
    }

    /** The place of one operation in the limit of its key. Closing it gives the place back unless the operation succeeded. */
    public final class Granted implements Entry, AutoCloseable {
        private final String key;
        private final String operation;
        /** Set once the place was counted or given back, so that a later holder of the same operation is not touched. */
        private boolean settled;

        private Granted(String key, String operation) {
            this.key = key;
            this.operation = operation;
        }

        /** The operation succeeded: it counts for the window that starts now. Has no effect on a place that was closed or counted already. */
        public void succeeded() {
            synchronized (usages) {
                Usage usage = usages.get(key);
                if (!settled && usage != null) {
                    settled = true;
                    usage.running.remove(operation);
                    usage.succeeded.addLast(nanos.getAsLong());
                    // The table stays ordered by the last success.
                    usages.putLast(key, usage);
                }
            }
        }

        @Override
        public void close() {
            synchronized (usages) {
                Usage usage = usages.get(key);
                if (!settled && usage != null) {
                    settled = true;
                    usage.running.remove(operation);
                    if (usage.size() == 0) {
                        usages.remove(key);
                    }
                }
            }
        }
    }

    private final LinkedHashMap<String, Usage> usages = new LinkedHashMap<>();
    private final LongSupplier nanos;
    private final int allowed;
    private final long window;
    private final int maxKeys;

    /**
     * Creates a limiter.
     *
     * @param nanos the monotonic time in nanoseconds, {@code System::nanoTime} in a server
     * @param allowed the successes of a key within a window, running operations included; at least 1, {@link Integer#MAX_VALUE} for practically no limit
     * @param window how long a success counts; strictly positive and fit in nanoseconds in a {@code long}
     * @param maxKeys the keys tracked at once; at least 1
     * @throws NullPointerException when {@code nanos} or {@code window} is null
     * @throws IllegalArgumentException when a value is outside its range
     */
    public SuccessLimiter(LongSupplier nanos, int allowed, Duration window, int maxKeys) {
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.window = Windows.nanos(allowed, window);
        if (maxKeys < 1) {
            throw new IllegalArgumentException("maxKeys must be at least 1: " + maxKeys);
        }
        this.allowed = allowed;
        this.maxKeys = maxKeys;
    }

    /**
     * Takes a place in the limit of {@code key} for {@code operation}.
     *
     * @param key what the limit belongs to
     * @param operation what is being done, unique within the key: a second call for it while the first holds its place is a {@link Duplicate}
     * @return the place, which the caller closes, or why there is none
     * @throws NullPointerException when an argument is null
     */
    public Entry enter(String key, String operation) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(operation, "operation");
        synchronized (usages) {
            long now = nanos.getAsLong();
            Usage usage = usages.get(key);
            if (usage == null) {
                if (usages.size() >= maxKeys) {
                    forgetIdleHead(now);
                    if (usages.size() >= maxKeys) {
                        return new Limited();
                    }
                }
                usage = new Usage();
                usages.put(key, usage);
            }
            if (usage.running.contains(operation)) {
                return new Duplicate();
            }
            usage.forgetExpired(now, window);
            if (usage.size() >= allowed) {
                return new Limited();
            }
            usage.running.add(operation);
            return new Granted(key, operation);
        }
    }

    /** Moves the keys with running operations off the head, then forgets the head if it uses nothing of its limit: one key is looked at, not the table. */
    private void forgetIdleHead(long now) {
        for (int turns = usages.size(); turns > 0; turns--) {
            Map.Entry<String, Usage> head = usages.firstEntry();
            if (head.getValue().running.isEmpty()) {
                break;
            }
            usages.putLast(head.getKey(), head.getValue());
        }
        Usage head = usages.firstEntry().getValue();
        head.forgetExpired(now, window);
        if (head.size() == 0) {
            usages.pollFirstEntry();
        }
    }
}
