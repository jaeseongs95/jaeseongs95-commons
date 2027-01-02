// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.Serial;
import java.io.Serializable;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.logging.Logging;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestResult;
import org.jspecify.annotations.Nullable;

/**
 * Runs the test classes and the methods of each class of a test task in a random order, so that a test that starts from what another one left fails in some run. Each run of a task takes a
 * seed of its own and says it at the start and after a failure; {@code -P<prefix>.test.seed=N} ({@code <prefix>} is {@code commons.propertyPrefix}) runs that order again.
 * <a href="https://docs.junit.org/current/user-guide/#writing-tests-test-execution-order">JUnit, test execution order</a>
 */
public final class RandomTestOrder {
    private static final String SEED = "junit.jupiter.execution.order.random.seed";

    private RandomTestOrder() {
    }

    /**
     * Gives a Test task the random order.
     *
     * @param project the project of the task
     * @param test the task, which runs on the JUnit Platform
     * @throws GradleException if the given seed is not a whole number
     */
    public static void apply(Project project, Test test) {
        String property = new ConsumerSettings(project.getProviders()).name("test.seed");
        Optional<String> given = Optional.ofNullable(project.getProviders().gradleProperty(property).getOrNull());
        // A given seed is another run than the one before it; a chosen one is not a reason to run the same code again.
        given.ifPresent(seed -> test.getInputs().property(property, seed));
        test.systemProperty("junit.jupiter.testmethod.order.default", "org.junit.jupiter.api.MethodOrderer$Random");
        test.systemProperty("junit.jupiter.testclass.order.default", "org.junit.jupiter.api.ClassOrderer$Random");
        Seed seed = new Seed(property, given.map(value -> parse(property, value)).orElse(null));
        test.doFirst(seed);
        test.addTestListener(seed);
    }

    private static Long parse(String property, String value) {
        try {
            return Long.valueOf(value.strip());
        } catch (NumberFormatException notANumber) {
            throw new GradleException(property + " must be a whole number, not '" + value + "'", notANumber);
        }
    }

    /** The seed of one run of a test task: chosen when the task runs, so that a kept configuration does not keep it. */
    private static final class Seed implements Action<Task>, TestListener, Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private final String property;
        private final @Nullable Long given;
        private long chosen;

        private Seed(String property, @Nullable Long given) {
            this.property = property;
            this.given = given;
        }

        @Override
        public void execute(Task task) {
            chosen = given != null ? given : ThreadLocalRandom.current().nextLong(Long.MAX_VALUE);
            ((Test) task).systemProperty(SEED, chosen);
            task.getLogger().lifecycle("{}: {}", task.getPath(), rerun());
        }

        private String rerun() {
            return "test order seed " + chosen + " (run this order again with -P" + property + "=" + chosen + ")";
        }

        @Override
        public void afterSuite(TestDescriptor suite, TestResult result) {
            if (suite.getParent() == null && result.getResultType() == TestResult.ResultType.FAILURE) {
                Logging.getLogger(RandomTestOrder.class).error("Tests failed with {}", rerun());
            }
        }

        @Override
        public void beforeSuite(TestDescriptor suite) {
            // nothing to do before a suite
        }

        @Override
        public void beforeTest(TestDescriptor test) {
            // nothing to do before a test
        }

        @Override
        public void afterTest(TestDescriptor test, TestResult result) {
            // the failure of the whole task says the seed
        }
    }
}
