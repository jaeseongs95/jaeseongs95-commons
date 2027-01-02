// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The threads of the calls one overlap makes. Closing interrupts what still runs and waits no longer than the limit ({@code ExecutorService.close()} would wait without an end); a
 * thread that is still there then fails the test with its name and stack, and in try-with-resources that failure is added to one the calls already ended with.
 */
final class Calls implements AutoCloseable {
    private final Duration limit;
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final ExecutorService pool;

    Calls(Duration limit) {
        this.limit = limit;
        // Platform threads, as in the shared parallel runner: a blocked JDBC call pins a virtual thread's carrier.
        this.pool = Executors.newCachedThreadPool(task -> {
            Thread thread = Thread.ofPlatform().daemon().name("overlap-" + threads.size()).unstarted(task);
            threads.add(thread);
            return thread;
        });
    }

    <T> Future<T> start(Callable<T> call) {
        return pool.submit(call);
    }

    /** What {@code run} answered within the limit. */
    <T> T answer(Future<T> run) throws ExecutionException, InterruptedException {
        try {
            return run.get(limit.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException stuck) {
            throw new AssertionError("a call did not end within " + limit, stuck);
        }
    }

    @Override
    public void close() {
        pool.shutdownNow();
        try {
            if (pool.awaitTermination(limit.toNanos(), TimeUnit.NANOSECONDS)) {
                return;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return;
        }
        StringBuilder running = new StringBuilder("threads of the overlapping calls still run " + limit + " after they were interrupted:");
        for (Thread thread : threads) {
            if (thread.isAlive()) {
                running.append(System.lineSeparator()).append(thread.getName());
                for (StackTraceElement frame : thread.getStackTrace()) {
                    running.append(System.lineSeparator()).append("    at ").append(frame);
                }
            }
        }
        throw new AssertionError(running.toString());
    }
}
