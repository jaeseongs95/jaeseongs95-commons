// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import org.jspecify.annotations.Nullable;

/** The end of what holds several resources. */
final class Closing {
    private Closing() {
    }

    /** Runs every step in order, also after one that failed; the first failure is thrown with the later ones suppressed in it. */
    static void runAll(List<AutoCloseable> steps) {
        Throwable first = null;
        for (AutoCloseable step : steps) {
            try {
                step.close();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                first = joined(first, interrupted);
            } catch (Exception | Error failure) {
                first = joined(first, failure);
            }
        }
        switch (first) {
            case null -> {
            }
            case RuntimeException failure -> throw failure;
            case Error failure -> throw failure;
            default -> throw new IllegalStateException("closing a test database failed: " + first.getMessage(), first);
        }
    }

    /** Waits for the end of a close that another thread runs; an interrupt does not end the wait and stays set. */
    static void await(CountDownLatch ended) {
        boolean interrupted = false;
        while (true) {
            try {
                ended.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static Throwable joined(@Nullable Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        if (first != next) {
            first.addSuppressed(next);
        }
        return first;
    }
}
