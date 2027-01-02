// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;

/**
 * Registers {@code verifyRuntimeClasspath} ({@link VerifyRuntimeClasspathTask}), part of {@code check}. Its rules come from the comma separated properties
 * {@code <prefix>.runtimeClasspath.forbidden}, {@code .allowed} and {@code .forbiddenProjects} ({@code <prefix>} is {@code commons.propertyPrefix}); a module can add its own on the task.
 */
public abstract class RuntimeClasspathPlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public RuntimeClasspathPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        String name = project.getPath();
        var verify = project.getTasks().register("verifyRuntimeClasspath", VerifyRuntimeClasspathTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when a forbidden artifact or project is on the runtime class path of the module.");
            task.getModuleName().set(name);
            task.getForbidden().addAll(settings.list("runtimeClasspath.forbidden", List.of()));
            task.getAllowed().addAll(settings.list("runtimeClasspath.allowed", List.of()));
            task.getForbiddenProjects().addAll(settings.list("runtimeClasspath.forbiddenProjects", List.of()));
            task.getRuntimeProjects().addAll(RuntimeComponents.projects(project, JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME));
            task.getRuntimeArtifacts().addAll(RuntimeComponents.external(project, JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME)
                    .map(ids -> ids.stream().map(id -> id.getGroup() + ":" + id.getModule() + ":" + id.getVersion()).toList()));
        });
        project.getTasks().named("check", task -> task.dependsOn(verify));
    }
}
