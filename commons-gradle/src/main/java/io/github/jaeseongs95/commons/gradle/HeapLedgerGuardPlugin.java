// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.IsolatedAction;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.initialization.Settings;
import org.jspecify.annotations.NonNull;

/**
 * Applied by the settings of the build: with the heap ledger on, it refuses a build that runs a task that starts a JVM in a project without {@link HeapLedgerPlugin}, because its heap would
 * be reserved by nothing. No project can look at another's tasks or plugins under <a href="https://docs.gradle.org/current/userguide/isolated_projects.html">isolated projects</a>, so each
 * project checks itself, by a callback that Gradle isolates for each project ({@code gradle.lifecycle.beforeProject}, registered by the settings as the same guide says).
 */
public abstract class HeapLedgerGuardPlugin implements Plugin<Settings> {
    @Override
    public void apply(Settings settings) {
        settings.getGradle().getLifecycle().beforeProject(new Guard());
    }

    private record Guard() implements IsolatedAction<Project> {
        @Override
        public void execute(@NonNull Project project) {
            if (!HeapLedgerPlugin.isOn(project)) {
                return;
            }
            List<Task> jvmTasks = new ArrayList<>();
            project.getTasks().configureEach(task -> {
                if (HeapLedgerPlugin.startsJvm(task)) {
                    jvmTasks.add(task);
                }
            });
            project.getGradle().getTaskGraph().whenReady(graph -> jvmTasks.stream().filter(graph::hasTask).findFirst().ifPresent(task -> {
                if (!project.getPluginManager().hasPlugin(HeapLedgerPlugin.ID)) {
                    throw new GradleException("The heap ledger is on and " + task.getPath() + " starts a JVM, but its project does not apply the plugin " + HeapLedgerPlugin.ID);
                }
            }));
        }
    }
}
