// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import io.github.jaeseongs95.commons.files.FileLocks;

/** A clock that moves only when a wait pauses; a lock that is held is found held at once, and the whole wait passes on the clock. */
final class FakeTicker implements Ticker {

    private final AtomicLong nanos = new AtomicLong();

    @Override
    public long nanoTime() {
        return nanos.get();
    }

    @Override
    public void sleep(long millis) {
        nanos.addAndGet(millis * 1_000_000L);
    }

    @Override
    public Closeable awaitLock(Path file, long millis) throws IOException {
        try {
            return FileLocks.lock(file, Duration.ZERO);
        } catch (FileLocks.Busy held) {
            sleep(millis);
            throw held;
        }
    }
}
