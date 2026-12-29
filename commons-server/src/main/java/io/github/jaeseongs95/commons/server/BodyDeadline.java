// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SafeFailure;

/**
 * The time a reader of a response body gives it: when it passes, the stream is closed, which is what ends a read that waits for bytes that do not come. A stream that was closed can
 * fail the read or answer the end of the body, so what was read counts only when {@link #passed()} is false after it.
 */
@Slf4j
public final class BodyDeadline implements AutoCloseable {
    private final AtomicBoolean passed = new AtomicBoolean();
    private final CompletableFuture<@Nullable Void> read = new CompletableFuture<>();

    /**
     * Starts the time.
     *
     * @param body the stream that is closed when the time passes
     * @param time how long the reading may take
     */
    public BodyDeadline(InputStream body, Duration time) {
        read.orTimeout(time.toNanos(), TimeUnit.NANOSECONDS).whenCompleteAsync((_, failure) -> {
            if (failure instanceof TimeoutException) {
                passed.set(true); // before the close, so that the read it ends finds it set
                try {
                    body.close();
                } catch (IOException notClosed) {
                    LOG.warn("The body of a late answer could not be closed", SafeFailure.capture(notClosed));
                }
            }
        });
    }

    /** Whether the time passed before the reading ended. */
    public boolean passed() {
        return passed.get();
    }

    /** The reading ended: the time is no longer kept. */
    @Override
    public void close() {
        read.complete(null);
    }
}
