// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.tasks.testing.Test;

/**
 * Every Test task of the module runs apart from the machine and the session that start Gradle: its own home and temporary folders, no variables of agent sessions or of the product, none of
 * the withheld tokens ({@link WithheldEnvironment}), and its result is never taken from the build cache. The extension {@code testSuites} ({@link TestSuites}) says what the module adds.
 */
public abstract class TestIsolationPlugin implements Plugin<Project> {
    /** The id under which this plugin is registered. */
    static final String ID = "io.github.jaeseongs95.commons.test-isolation";

    /** Creates the plugin; instantiated by Gradle. */
    public TestIsolationPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        TestSuites suites = TestSuites.of(project);
        project.getTasks().withType(Test.class).configureEach(test -> {
            boolean suite = TestSuites.isSuite(TestSuites.suiteOf(test.getName()));
            TestIsolation.isolate(project, test, suite ? suites.getPrivateTemporaryFolder() : project.getProviders().provider(() -> false));
            // A test run is run again and not replayed from the build cache (org.gradle.caching): the tests start real processes and servers, use ports and the machine's databases,
            // and their point is that they ran here and now. https://docs.gradle.org/current/javadoc/org/gradle/api/tasks/TaskOutputs.html
            test.getOutputs().doNotCacheIf("a test run is run, not replayed: it starts processes and reads the machine", _ -> true);
        });
    }
}
