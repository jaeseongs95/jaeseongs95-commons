// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.tasks.testing.Test;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;

/**
 * Coverage is measured when it is asked for: a build that runs a JaCoCo report, by whatever name or dependency it got there, or one with {@code -P<prefix>.coverage=true} ({@code <prefix>} is the
 * Gradle property {@code commons.propertyPrefix}). The JaCoCo agent slows every test JVM and every JVM a test starts with it, and a run that does not report coverage has no use for it.
 *
 * <p>No project looks at the tasks of another (<a href="https://docs.gradle.org/current/userguide/isolated_projects.html">isolated projects</a>: the task graph shows a project its own tasks
 * only). Every module has a task {@link #MARKER}, which does nothing and builds the module's coverage data as other projects take it ({@link JavaConventionsPlugin}). Whatever reads coverage
 * takes that data of every module by dependency management and depends on it (the reports of the modules), so Gradle puts the marker of each
 * module into the graph, and the module finds its own there. A reader of coverage that does not depend on the data would leave the agent off: it must take the data the same way.
 */
public final class Coverage {
    /** The task of a module that is in the build when something reads its coverage. */
    static final String MARKER = "coverageRequested";

    private Coverage() {
    }

    /**
     * Runs the action on every Test task of the project that this build runs, when the build measures coverage. That is known when the task graph is; the tasks may still be configured then.
     * The project is a module that applies {@link JavaConventionsPlugin}.
     *
     * @param project the Gradle project whose test tasks are configured
     * @param action the action to run on each scheduled test task when coverage is measured
     */
    public static void whenMeasured(Project project, Action<? super Test> action) {
        boolean stated = new ConsumerSettings(project.getProviders()).property("coverage").map(Boolean::parseBoolean).getOrElse(false);
        // The tasks the build runs are among those Gradle makes, which this sees as they are made.
        List<Test> tests = new ArrayList<>();
        project.getTasks().withType(Test.class).configureEach(tests::add);
        String marker = (":".equals(project.getPath()) ? "" : project.getPath()) + ":" + MARKER;
        project.getGradle().getTaskGraph().whenReady(graph -> {
            if (stated || graph.hasTask(marker)) {
                List.copyOf(tests).stream().filter(graph::hasTask).forEach(action::execute);
            }
        });
    }

    /** Registers the marker, turns the agent of JaCoCo off for every Test task of the project, and on again for those of a build that measures coverage. */
    static void wire(Project project) {
        project.getTasks().register(MARKER, task -> task.setDescription("Does nothing. It is in a build that reads this module's coverage data, which turns the JaCoCo agent on."));
        project.getTasks().withType(Test.class).configureEach(test -> agent(test).setEnabled(false));
        whenMeasured(project, test -> agent(test).setEnabled(true));
    }

    private static JacocoTaskExtension agent(Test test) {
        return test.getExtensions().getByType(JacocoTaskExtension.class);
    }
}
