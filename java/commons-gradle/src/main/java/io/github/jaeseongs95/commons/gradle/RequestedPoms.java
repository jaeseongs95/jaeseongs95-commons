// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.artifacts.query.ArtifactResolutionQuery;
import org.gradle.api.artifacts.result.ArtifactResult;
import org.gradle.api.artifacts.result.ComponentArtifactsResult;
import org.gradle.api.artifacts.result.ComponentResult;
import org.gradle.api.artifacts.result.DependencyResult;
import org.gradle.api.artifacts.result.ResolvedArtifactResult;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.artifacts.result.UnresolvedArtifactResult;
import org.gradle.api.artifacts.result.UnresolvedComponentResult;
import org.gradle.maven.MavenModule;
import org.gradle.maven.MavenPomArtifact;

/**
 * The POMs of the module versions that a resolved graph asked for and did not select: the versions a constraint or a conflict pushed aside. An IDE import asks for those POMs
 * too, and Gradle's dependency verification checks every file a build downloads, so a build that asks for them as the IDE does fails on the command line where the IDE import
 * would fail (<a href="https://docs.gradle.org/current/userguide/dependency_verification.html">Gradle, verifying dependencies</a>). They are asked for with an artifact resolution
 * query ({@code DependencyHandler.createArtifactResolutionQuery}, <a href="https://docs.gradle.org/current/javadoc/org/gradle/api/artifacts/query/ArtifactResolutionQuery.html">API</a>);
 * reading a result's file is what makes Gradle verify it, and the parent POMs read on the way.
 */
final class RequestedPoms {
    /** A version that names no one release (a range or a dynamic version) has no POM of its own. */
    private static final Pattern NOT_ONE_RELEASE = Pattern.compile("[\\[\\](),+]|^latest\\.");

    private RequestedPoms() {
    }

    /** The graph of every configuration of the project that can be resolved. */
    static List<ResolvedComponentResult> graphs(ConfigurationContainer configurations) {
        // A copy: resolving a configuration can add one (the default dependencies of a plugin's).
        List<ResolvedComponentResult> roots = new ArrayList<>();
        for (Configuration configuration : List.copyOf(configurations)) {
            if (configuration.isCanBeResolved()) {
                roots.add(configuration.getIncoming().getResolutionResult().getRootComponent().get());
            }
        }
        return roots;
    }

    /** The module versions, as {@code group:name:version}, that the graphs asked for and that are not what they selected. */
    static Set<String> pushedAside(Collection<ResolvedComponentResult> roots) {
        Set<String> pushedAside = new TreeSet<>();
        Set<ResolvedComponentResult> seen = new HashSet<>();
        Deque<ResolvedComponentResult> open = new ArrayDeque<>(roots);
        while (!open.isEmpty()) {
            ResolvedComponentResult component = open.pop();
            if (!seen.add(component)) {
                continue;
            }
            for (DependencyResult dependency : component.getDependencies()) {
                if (!(dependency instanceof ResolvedDependencyResult resolved)) {
                    continue;
                }
                ResolvedComponentResult selected = resolved.getSelected();
                open.push(selected);
                if (dependency.getRequested() instanceof ModuleComponentSelector asked && selected.getId() instanceof ModuleComponentIdentifier chosen) {
                    String version = asked.getVersion();
                    boolean other = !asked.getGroup().equals(chosen.getGroup()) || !asked.getModule().equals(chosen.getModule()) || !version.equals(chosen.getVersion());
                    if (other && !version.isEmpty() && !NOT_ONE_RELEASE.matcher(version).find()) {
                        pushedAside.add(asked.getGroup() + ":" + asked.getModule() + ":" + version);
                    }
                }
            }
        }
        return pushedAside;
    }

    /** The POM files of the module versions, downloaded and verified; a POM that cannot be had or does not verify fails. */
    static Set<File> poms(DependencyHandler dependencies, Set<String> modules) {
        Set<File> files = new LinkedHashSet<>();
        if (modules.isEmpty()) {
            return files;
        }
        ArtifactResolutionQuery query = dependencies.createArtifactResolutionQuery();
        for (String module : modules) {
            String[] parts = module.split(":", 3);
            query.forModule(parts[0], parts[1], parts[2]);
        }
        for (ComponentResult component : query.withArtifacts(MavenModule.class, List.of(MavenPomArtifact.class)).execute().getComponents()) {
            if (component instanceof UnresolvedComponentResult unresolved) {
                throw new GradleException("The POM of " + unresolved.getId() + " cannot be had", unresolved.getFailure());
            }
            for (ArtifactResult pom : ((ComponentArtifactsResult) component).getArtifacts(MavenPomArtifact.class)) {
                if (pom instanceof UnresolvedArtifactResult unresolved) {
                    throw new GradleException("The POM " + unresolved.getId() + " cannot be had", unresolved.getFailure());
                }
                files.add(((ResolvedArtifactResult) pom).getFile());
            }
        }
        return files;
    }
}
