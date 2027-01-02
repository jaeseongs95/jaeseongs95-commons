// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ResolvableDependencies;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;

/** What a resolved class path of a module holds, as providers that keep no configuration, which the configuration cache could not store. */
final class RuntimeComponents {
    private RuntimeComponents() {
    }

    /** The external modules of the artifacts of the run time class path. */
    static Provider<List<ModuleComponentIdentifier>> external(Project project) {
        // The view leaves the projects of the build out before their artifacts are asked for, so that no jar of one is built to read a name.
        var view = runtimeClasspath(project).artifactView(filtered -> filtered.componentFilter(ModuleComponentIdentifier.class::isInstance));
        return view.getArtifacts().getResolvedArtifacts().map(artifacts -> artifacts.stream()
                .map(artifact -> artifact.getId().getComponentIdentifier())
                .filter(ModuleComponentIdentifier.class::isInstance)
                .map(ModuleComponentIdentifier.class::cast)
                .toList());
    }

    /** The paths of the projects of the build in the dependency graph of the run time class path. */
    static Provider<List<String>> projects(Project project) {
        return runtimeClasspath(project).getResolutionResult().getRootComponent().map(RuntimeComponents::projectPaths);
    }

    private static ResolvableDependencies runtimeClasspath(Project project) {
        return project.getConfigurations().getByName(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME).getIncoming();
    }

    private static List<String> projectPaths(ResolvedComponentResult root) {
        Set<String> paths = new TreeSet<>();
        Deque<ResolvedComponentResult> pending = new ArrayDeque<>(List.of(root));
        Set<ResolvedComponentResult> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            ResolvedComponentResult component = pending.pop();
            if (!seen.add(component)) {
                continue;
            }
            if (component != root && component.getId() instanceof ProjectComponentIdentifier projectId) {
                paths.add(projectId.getProjectPath());
            }
            for (var dependency : component.getDependencies()) {
                if (dependency instanceof ResolvedDependencyResult resolved) {
                    pending.push(resolved.getSelected());
                }
            }
        }
        return List.copyOf(paths);
    }
}
