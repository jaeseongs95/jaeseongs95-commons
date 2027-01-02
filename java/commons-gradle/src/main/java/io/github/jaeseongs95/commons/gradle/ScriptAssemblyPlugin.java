// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

/**
 * Gives the project the task {@code assembleScripts}, which runs every {@link AssembleScriptTask} that the build registers. It is
 * not part of {@code build} or {@code check}: the scripts it writes are files that a project commits, so a build writes them only
 * when it is asked to.
 */
public abstract class ScriptAssemblyPlugin implements Plugin<Project> {
    /** The name of the task. */
    static final String TASK = "assembleScripts";

    /** Creates the plugin; instantiated by Gradle. */
    public ScriptAssemblyPlugin() {
    }

    @Override
    public void apply(Project project) {
        var scripts = project.getTasks().withType(AssembleScriptTask.class);
        project.getTasks().register(TASK, task -> {
            task.setGroup("build");
            task.setDescription("Writes the scripts that are assembled from a template and fragments.");
            task.dependsOn(scripts);
        });
    }
}
