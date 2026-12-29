// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestResult;

/**
 * The number of tests the Test tasks of a build ran, one line for each task when it ends and the sum of all when the build does. The numbers are those Gradle gives the listener of a task
 * ({@link Counter}) for its whole run, so a task that ran no test in this build (up to date, skipped) is not counted.
 */
public abstract class TestSummaryService implements BuildService<BuildServiceParameters.None>, AutoCloseable {
    private static final Logger LOGGER = Logging.getLogger(TestSummaryService.class);
    private static final String LINE = "================================================================";

    /** Creates the build service; instantiated by Gradle. */
    public TestSummaryService() {
    }

    private record Counts(long success, long fail, long skip) {
        long total() {
            return success + fail + skip;
        }

        String text() {
            return "success: " + success + ", fail: " + fail + ", skip: " + skip + " (total: " + total() + ")";
        }
    }

    private final Map<String, Counts> results = new ConcurrentSkipListMap<>();

    private void add(String taskPath, TestResult result) {
        Counts counts = new Counts(result.getSuccessfulTestCount(), result.getFailedTestCount(), result.getSkippedTestCount());
        results.put(taskPath, counts);
        LOGGER.quiet("[TEST SUMMARY] {} => {}", taskPath, counts.text());
    }

    @Override
    public void close() {
        summary().forEach(LOGGER::quiet);
    }

    /** The lines of the whole build: none when no task ran a test. */
    List<String> summary() {
        if (results.isEmpty()) {
            return List.of();
        }
        Counts all = new Counts(sum(Counts::success), sum(Counts::fail), sum(Counts::skip));
        List<String> lines = new ArrayList<>(List.of(LINE, "[ALL TESTS SUMMARY] " + all.text()));
        String failed = results.entrySet().stream().filter(entry -> entry.getValue().fail() > 0).map(entry -> entry.getKey() + "(fail=" + entry.getValue().fail() + ")")
                .collect(Collectors.joining(", "));
        if (!failed.isEmpty()) {
            lines.add("[FAILED TASKS] " + failed);
        }
        lines.add(LINE);
        return lines;
    }

    private long sum(ToLongFunction<Counts> part) {
        return results.values().stream().mapToLong(part).sum();
    }

    /**
     * Gives the service the result of the suite that has no parent, which is the whole run of the task. It holds the provider of the service and a name, which the configuration cache can store.
     */
    record Counter(String taskPath, Provider<TestSummaryService> service) implements TestListener {
        @Override
        public void beforeSuite(TestDescriptor suite) {
            // only the end of the run is counted
        }

        @Override
        public void afterSuite(TestDescriptor suite, TestResult result) {
            if (suite.getParent() == null) {
                service.get().add(taskPath, result);
            }
        }

        @Override
        public void beforeTest(TestDescriptor test) {
            // only the end of the run is counted
        }

        @Override
        public void afterTest(TestDescriptor test, TestResult result) {
            // only the end of the run is counted
        }
    }
}
