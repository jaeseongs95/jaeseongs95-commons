// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.tasks.testing.Test;

/**
 * Lets a test task run its classes at the same time in one test JVM (JUnit Jupiter parallel execution). The threads take the classes from one queue, so a long class holds up one thread
 * only. Several test JVMs do not do that: Gradle hands the classes out in turn when the task starts, whatever they take. The methods of a class run one after the other unless the class says
 * otherwise with {@code @Execution}, and a test that changes state of the JVM says so with {@code @Isolated} or {@code @ResourceLock}.
 * <a href="https://docs.junit.org/current/user-guide/#writing-tests-parallel-execution">JUnit, parallel execution</a>
 */
public final class ConcurrentClasses {
    private static final String PARALLEL = "junit.jupiter.execution.parallel.";

    private ConcurrentClasses() {
    }

    /**
     * One thread per processor: for tests that compute.
     *
     * @param test the task
     */
    public static void perProcessor(Test test) {
        enable(test);
        test.systemProperty(PARALLEL + "config.strategy", "dynamic");
    }

    /**
     * A fixed number of threads in the one JVM of the task: for tests that wait for the processes they start or for a server, whose memory sets the number. A thread that waits is not replaced
     * by another one.
     *
     * @param test the task
     * @param threads the number of threads, at least 1
     * @throws IllegalArgumentException if {@code threads} is less than 1
     */
    public static void fixed(Test test, int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be at least 1, not " + threads);
        }
        enable(test);
        test.setMaxParallelForks(1);
        test.systemProperty(PARALLEL + "config.strategy", "fixed");
        test.systemProperty(PARALLEL + "config.fixed.parallelism", threads);
        test.systemProperty(PARALLEL + "config.fixed.max-pool-size", threads);
    }

    private static void enable(Test test) {
        test.systemProperty(PARALLEL + "enabled", true);
        test.systemProperty(PARALLEL + "mode.default", "same_thread");
        test.systemProperty(PARALLEL + "mode.classes.default", "concurrent");
        // A Spring test context that no class uses is paused, but a class counts as a user only some time after it has got the context: in between, the end of another class can stop what
        // the first one works with. Without Spring the property is read by nobody.
        test.systemProperty("spring.test.context.cache.pause", "never");
    }
}
