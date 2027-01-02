// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

/**
 * Registers {@code testTimeSummary} ({@link TestTimeSummaryTask}), usually on the root project: it reads the results of this project and of every project below it, and writes
 * {@code build/reports/test-times/summary.txt}. It starts no test; in a build that runs tests ({@code check testTimeSummary}) it runs after those of every module that has test suites
 * ({@link TestSuites}, which {@code test-conventions}, {@code coverage} and {@code database-tests} give it).
 */
public abstract class TestTimeSummaryPlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public TestTimeSummaryPlugin() {
    }

    @Override
    public void apply(Project project) {
        List<String> paths = new ArrayList<>();
        var task = project.getTasks().register("testTimeSummary", TestTimeSummaryTask.class, summary -> {
            summary.setGroup("verification");
            summary.setDescription("Prints the times of the last test run per module and suite, and the slowest test classes.");
            summary.getSlowest().convention(15);
            summary.getReport().set(project.getLayout().getBuildDirectory().file("reports/test-times/summary.txt"));
        });
        project.getAllprojects().forEach(each -> {
            // The path and the folder of another project are read, which isolated projects allow.
            String path = each.getPath();
            paths.add(path);
            String label = path.equals(":") ? "." : path.substring(1);
            String folder = each.getProjectDir().getAbsolutePath();
            task.configure(summary -> summary.getModules().put(label, folder));
        });
        var tested = ModuleOutputs.take(project, "testTimeSummaryTasks", ModuleOutputs.TEST_TASKS, paths);
        var order = tested.get().getIncoming().artifactView(view -> view.lenient(true)).getFiles();
        task.configure(summary -> summary.mustRunAfter(order));
    }
}
