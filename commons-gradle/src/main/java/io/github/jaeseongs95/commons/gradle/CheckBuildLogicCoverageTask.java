// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Fails when the included build build-logic is not part of the Sonar analysis or of its coverage: the properties {@code sonar.sources}, {@code sonar.tests} and
 * {@code sonar.coverage.jacoco.xmlReportPaths} must name it, no skip/exclusion/inclusion property may drop it, and the JaCoCo report must hold every main source. The root script gives it the
 * properties the sonar task computes, not a copy. The task declares no output, so it runs every time. See {@link BuildLogicCoverageCheck}.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class CheckBuildLogicCoverageTask extends DefaultTask {
    /**
     * The properties of the root project exactly as the sonar task computes them (every sonar block, then -Dsonar.* of the command line). They are read when the task runs and are not an input: the map
     * names classpaths that only the resolver tasks make safe to read, and the configuration cache cannot store it, so the root script declares the task incompatible with that cache.
     */
    @Internal
    public abstract MapProperty<String, String> getSonarProperties();

    /** The root project directory fallback used to resolve relative Sonar scope patterns when {@code sonar.projectBaseDir} is absent. */
    @Internal
    public abstract DirectoryProperty getProjectBaseDir();

    /** The folder build-logic/src/main/java. */
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getMainSources();

    /** The folder build-logic/src/test/java. */
    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getTestSources();

    /** The XML file that jacocoBuildLogicReport writes. It is not an input property so that a missing file is reported by the check, with the way to produce it. */
    @Internal
    public abstract RegularFileProperty getReport();

    @TaskAction
    public void check() {
        Path baseDir = getProjectBaseDir().isPresent() ? getProjectBaseDir().get().getAsFile().toPath() : null;
        Path main = getMainSources().get().getAsFile().toPath();
        Path test = getTestSources().get().getAsFile().toPath();
        Path report = getReport().get().getAsFile().toPath();
        List<String> problems = new ArrayList<>(BuildLogicCoverageCheck.sonarProblems(getSonarProperties().get(), baseDir, main, test, report));
        problems.addAll(BuildLogicCoverageCheck.reportProblems(report, main));
        if (!problems.isEmpty()) {
            throw new GradleException("build-logic is not fully analyzed and measured by Sonar:\n - " + String.join("\n - ", problems));
        }
    }
}
