// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.jspecify.annotations.Nullable;

/**
 * Steps that need no order among themselves, such as stopping two services, run side by side, so that they take as long as the longest of them. Every step runs to its end
 * whether or not another fails.
 */
public final class SideBySide {
    private SideBySide() {
    }

    /** One step. */
    @FunctionalInterface
    public interface Step {
        /**
         * Does the step.
         *
         * @throws IOException when the step fails
         * @throws InterruptedException when the step is interrupted
         */
        void run() throws IOException, InterruptedException;
    }

    /**
     * Runs the steps, each on its own virtual thread, and returns when all have ended. The failure of the first step of the list that failed is thrown, with the others
     * suppressed in it. An interrupt of the calling thread interrupts the steps, and the method throws when they have ended.
     *
     * @param steps the steps; none is no failure
     * @throws IOException when the first failed step threw it
     * @throws InterruptedException when the calling thread is interrupted, or the first failed step threw it
     */
    public static void run(List<Step> steps) throws IOException, InterruptedException {
        List<Callable<@Nullable Void>> calls = List.copyOf(steps).stream().<Callable<@Nullable Void>>map(step -> () -> {
            step.run();
            return null;
        }).toList();
        List<Future<@Nullable Void>> ended;
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            ended = workers.invokeAll(calls);
        }
        List<Throwable> failures = new ArrayList<>();
        for (Future<@Nullable Void> step : ended) {
            try {
                step.get();
            } catch (ExecutionException failed) {
                failures.add(failed.getCause());
            }
        }
        if (failures.isEmpty()) {
            return;
        }
        Throwable first = failures.getFirst();
        // Two steps may throw one and the same exception, which cannot suppress itself.
        failures.stream().filter(other -> other != first).forEach(first::addSuppressed);
        switch (first) {
            case IOException failure -> throw failure;
            case InterruptedException interrupted -> throw interrupted;
            case RuntimeException failure -> throw failure;
            case Error error -> throw error;
            default -> throw new IllegalStateException(first);
        }
    }
}
