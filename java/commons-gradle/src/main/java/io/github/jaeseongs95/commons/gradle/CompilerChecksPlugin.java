// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * The checks of a module's declared versions ({@code checkManagedVersions}, {@link CheckManagedVersionsTask}) and compiler options ({@code checkCompilerWarnings},
 * {@link CheckCompilerWarningsTask}), both part of {@code check}.
 */
public abstract class CompilerChecksPlugin implements Plugin<Project> {
    private static final List<String> CLASS_PATHS = List.of("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath", "annotationProcessor", "testAnnotationProcessor");

    /** Creates the plugin; instantiated by Gradle. */
    public CompilerChecksPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        var versions = project.getTasks().register("checkManagedVersions", CheckManagedVersionsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when a dependency states a version although a BOM the module applies manages the library.");
            task.read(project, CLASS_PATHS);
        });
        project.getPluginManager().withPlugin("java-test-fixtures",
                _ -> versions.configure(task -> task.read(project, List.of("testFixturesCompileClasspath", "testFixturesRuntimeClasspath", "testFixturesAnnotationProcessor"))));
        var warnings = project.getTasks().register("checkCompilerWarnings", CheckCompilerWarningsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when a compile task of the module turns a warning of the compiler off.");
            task.read(project.getTasks().withType(JavaCompile.class));
        });
        project.getTasks().named("check", check -> check.dependsOn(versions, warnings));
    }
}
