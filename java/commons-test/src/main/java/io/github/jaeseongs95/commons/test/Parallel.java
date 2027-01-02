// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;

/**
 * Runs callables at the same time on platform threads and collects their outcomes. Platform threads, because a blocked JDBC call pins a virtual thread's carrier and a test JVM
 * with one processor would then never let the holder of a lock finish.
 */
public final class Parallel {
    private Parallel() {
    }

    /**
     * What one task ended with: its value or the exception it threw.
     *
     * @param <T> the value type
     * @param value the value, or {@code null} when the task failed (or returned none)
     * @param failure what the task threw, or {@code null}
     */
    public record Outcome<T>(@Nullable T value, @Nullable Throwable failure) {
        /**
         * Whether the task ended without an exception.
         *
         * @return {@code true} if there is no failure
         */
        public boolean succeeded() {
            return failure == null;
        }
    }

    /**
     * Runs all tasks at once (all start together) and returns the outcome of each, in task order.
     *
     * @param <T> the value type
     * @param tasks what to run
     * @param limit how long all of them together may take
     * @return the outcomes
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if a task did not end within the limit; the running tasks are interrupted
     */
    public static <T> List<Outcome<T>> all(List<Callable<T>> tasks, Duration limit) throws InterruptedException {
        return all(tasks, Math.max(1, tasks.size()), limit);
    }

    /**
     * {@link #all(List, Duration)} with at most {@code threads} tasks running at a time.
     *
     * @param <T> the value type
     * @param tasks what to run
     * @param threads the most tasks that run at once
     * @param limit how long all of them together may take
     * @return the outcomes
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if a task did not end within the limit; the running tasks are interrupted
     */
    public static <T> List<Outcome<T>> all(List<Callable<T>> tasks, int threads, Duration limit) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(1);
        try (Pool pool = new Pool(Executors.newFixedThreadPool(threads, Thread.ofPlatform().daemon().name("parallel-", 0).factory()))) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.executor().submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            long deadline = System.nanoTime() + limit.toNanos();
            start.countDown();
            List<Outcome<T>> outcomes = new ArrayList<>();
            for (Future<T> future : futures) {
                try {
                    outcomes.add(new Outcome<>(future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS), null));
                } catch (ExecutionException failed) {
                    outcomes.add(new Outcome<>(null, failed.getCause()));
                } catch (TimeoutException stuck) {
                    throw new AssertionError("the parallel run did not finish within " + limit, stuck);
                }
            }
            return outcomes;
        }
    }

    /** The threads of one run. Closing stops them without waiting: {@link ExecutorService#close()} would wait for a stuck task without limit. */
    private record Pool(ExecutorService executor) implements AutoCloseable {
        @Override
        public void close() {
            executor.shutdownNow();
        }
    }

    /**
     * The values of the outcomes, in order; when any task failed, fails with the first failure as the cause and the others suppressed.
     *
     * @param <T> the value type
     * @param outcomes the outcomes of {@link #all}
     * @return the values
     * @throws AssertionError if a task failed
     */
    public static <T> List<@Nullable T> values(List<Outcome<T>> outcomes) {
        Failures.report("a parallel task", outcomes.stream().flatMap(outcome -> java.util.stream.Stream.ofNullable(outcome.failure())).toList());
        List<@Nullable T> values = new ArrayList<>();
        outcomes.forEach(outcome -> values.add(outcome.value()));
        return values;
    }

    /**
     * Starts the task on its own platform thread and returns the future.
     *
     * @param <T> the value type
     * @param task what to run
     * @return the future of the task
     */
    public static <T> Future<T> start(Callable<T> task) {
        FutureTask<T> future = new FutureTask<>(task);
        Thread.ofPlatform().daemon().name("parallel-started").start(future);
        return future;
    }
}
