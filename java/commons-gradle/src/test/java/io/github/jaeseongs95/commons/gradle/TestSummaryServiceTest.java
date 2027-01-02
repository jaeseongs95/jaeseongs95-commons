// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestResult;
import org.gradle.testfixtures.ProjectBuilder;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The numbers of the test summary: those of the suite that is a task's whole run, and no line for a build that ran no test. */
@VeridgerKind("UNIT")
class TestSummaryServiceTest {
    private static final TestDescriptor WHOLE_RUN = answering(TestDescriptor.class, Map.of());
    private static final TestDescriptor ONE_CLASS = answering(TestDescriptor.class, Map.of("getParent", WHOLE_RUN));

    private final Project project = ProjectBuilder.builder().build();
    private final TestSummaryService service = new TestSummaryService() {
        @Override
        public BuildServiceParameters.@NonNull None getParameters() {
            throw new UnsupportedOperationException("the service has no parameters");
        }
    };
    private final Provider<TestSummaryService> provided = project.provider(() -> service);

    /** An object that answers the named methods and gives null for the others. */
    private static <T> T answering(Class<T> type, Map<String, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (_, method, _) -> answers.get(method.getName())));
    }

    private static TestResult result(long success, long fail, long skip) {
        return answering(TestResult.class, Map.of("getSuccessfulTestCount", success, "getFailedTestCount", fail, "getSkippedTestCount", skip));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0959")
    void theWholeRunOfEachTaskIsCountedOnceAndTheFailedTasksAreNamed() {
        var first = new TestSummaryService.Counter(":a:test", provided);
        first.afterSuite(ONE_CLASS, result(3, 1, 0));
        first.afterSuite(WHOLE_RUN, result(5, 1, 2));
        new TestSummaryService.Counter(":b:test", provided).afterSuite(WHOLE_RUN, result(4, 0, 0));

        List<String> lines = service.summary();

        assertEquals("[ALL TESTS SUMMARY] success: 9, fail: 1, skip: 2 (total: 12)", lines.get(1));
        assertEquals("[FAILED TASKS] :a:test(fail=1)", lines.get(2));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0960")
    void aBuildWhoseTestTasksDidNotRunHasNoSummary() {
        assertEquals(List.of(), service.summary());
    }
}
