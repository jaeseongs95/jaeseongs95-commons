// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.provider.ProviderFactory;

/**
 * Gives the project the task {@code verifyRequestedPoms}, part of {@code check}. It reads this project's configurations only (no other project's state, as
 * <a href="https://docs.gradle.org/current/userguide/isolated_projects.html">isolated projects</a> requires). The task holds files and no Gradle model object, as the
 * <a href="https://docs.gradle.org/current/userguide/configuration_cache_requirements.html">configuration cache</a> requires: the graphs and the query are read in the provider
 * of its input, when Gradle computes it.
 */
public abstract class RequestedPomsPlugin implements Plugin<Project> {
    /** The name of the task. */
    static final String TASK = "verifyRequestedPoms";

    /** Creates the plugin; instantiated by Gradle. */
    public RequestedPomsPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("base");
        ConfigurationContainer configurations = project.getConfigurations();
        DependencyHandler dependencies = project.getDependencies();
        ProviderFactory providers = project.getProviders();
        var verify = project.getTasks().register(TASK, VerifyRequestedPomsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Has the POMs of the versions that the dependency graphs did not select, as an IDE import does, so that dependency verification checks them.");
            task.getPoms().from(providers.provider(() -> RequestedPoms.poms(dependencies, RequestedPoms.pushedAside(RequestedPoms.graphs(configurations)))));
        });
        project.getTasks().named("check", check -> check.dependsOn(verify));
    }
}
