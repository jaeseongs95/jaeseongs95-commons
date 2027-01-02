// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.provider.Provider;
import org.gradle.language.base.plugins.LifecycleBasePlugin;

/**
 * Registers {@code verifyTrustedArtifactsOffClasspath} ({@link VerifyTrustedArtifactsTask}), part of {@code check}: every resolvable configuration of the project and its build script class path
 * are checked against the trust rules of {@code gradle/verification-metadata.xml} of the root folder, which must exist.
 */
public abstract class TrustedArtifactsPlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public TrustedArtifactsPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(LifecycleBasePlugin.class);
        var metadata = project.getRootDir().toPath().resolve("gradle/verification-metadata.xml").toFile();
        Provider<List<String>> patterns = project.getProviders().fileContents(project.getLayout().file(project.provider(() -> metadata)))
                .getAsText()
                .map(VerifyTrustedArtifactsTask::trustPatterns)
                .orElse(project.getProviders().provider(() -> {
                    throw new GradleException(metadata + " does not exist: there is no trust rule to check against");
                }));
        String scope = project.getPath();
        var verify = project.getTasks().register("verifyTrustedArtifactsOffClasspath", VerifyTrustedArtifactsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when an artifact that a trust rule of the dependency verification matches is resolved by the project.");
            task.getCheckedScope().set(scope);
            task.getTrustedFilePatterns().set(patterns);
            // The set is read when the task is configured, after the plugins of the module have added theirs.
            project.getConfigurations().stream().filter(Configuration::isCanBeResolved)
                    .forEach(configuration -> task.getResolvedFiles().addAll(VerifyTrustedArtifactsTask.resolvedFileNames(configuration.getName(), configuration)));
            task.getResolvedFiles().addAll(VerifyTrustedArtifactsTask.resolvedFileNames("buildscript classpath",
                    project.getBuildscript().getConfigurations().getByName("classpath")));
        });
        project.getTasks().named("check", task -> task.dependsOn(verify));
    }
}
