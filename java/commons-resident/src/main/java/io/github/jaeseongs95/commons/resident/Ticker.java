// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.LongSupplier;

import io.github.jaeseongs95.commons.files.FileLocks;

/**
 * The clock and the pauses of the waits of a client: the start of a program, the end of one, the budget of a call. A client uses {@link #SYSTEM}; a test gives one whose time moves
 * only when a wait pauses. A ticker is the clock of a {@code TimeBudget}.
 */
public interface Ticker extends LongSupplier {

    /** The monotonic clock of the JVM, {@link Thread#sleep} and {@link FileLocks}. */
    Ticker SYSTEM = new Ticker() {
        @Override
        public long nanoTime() {
            return System.nanoTime();
        }

        @Override
        public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }

        @Override
        public Closeable awaitLock(Path file, long millis) throws IOException {
            return FileLocks.lock(file, Duration.ofMillis(millis));
        }
    };

    /**
     * The time of this clock; only differences mean something, as with {@link System#nanoTime}.
     *
     * @return nanoseconds
     */
    long nanoTime();

    /**
     * Pauses the calling thread.
     *
     * @param millis how long
     * @throws InterruptedException when the thread is interrupted
     */
    void sleep(long millis) throws InterruptedException;

    /**
     * The exclusive lock of the lock file {@code file}, which exists, once it is free.
     *
     * @param file the lock file
     * @param millis how long to wait at most
     * @return what releases the lock
     * @throws FileLocks.Busy when the lock is still held at the end
     * @throws IOException when the lock cannot be taken
     */
    Closeable awaitLock(Path file, long millis) throws IOException;

    @Override
    default long getAsLong() {
        return nanoTime();
    }
}
