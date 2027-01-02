// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.BasePlugin;
import org.gradle.testing.jacoco.plugins.JacocoPlugin;
import org.gradle.testing.jacoco.tasks.JacocoReport;

/**
 * One coverage report of many modules, {@code jacocoAggregateReport}, usually on the root project: code that the tests of its module do not reach but those of another module do is counted.
 * The modules apply {@code coverage} ({@link CoveragePlugin}); the report takes their execution data, classes and sources through dependency management
 * (<a href="https://docs.gradle.org/current/userguide/how_to_share_outputs_between_projects.html">Gradle, sharing outputs between projects</a>), so no project reads the tasks of another.
 * Gradle's <a href="https://docs.gradle.org/current/userguide/jacoco_report_aggregation_plugin.html">jacoco-report-aggregation</a> plugin takes the data of one test suite only.
 *
 * <ul>
 * <li>{@code <prefix>.coverage.modules}: the paths of the modules; every project below this one when not given. {@code <prefix>.coverage.excludedModules} is left out of them.</li>
 * <li>The execution data is that of every suite of the modules, every other {@code .exec} file in their {@code build/jacoco} folders, and {@code coverageAggregate.executionData}
 * ({@link CoverageAggregateExtension}).</li>
 * </ul>
 *
 * <p>The report starts no test: it reads the data there is and comes after the tests this build runs. A build that runs it measures coverage ({@link Coverage}).
 */
public abstract class CoverageAggregatePlugin implements Plugin<Project> {
    private static final String EXTENSION = "coverageAggregate";
    private static final String REPORT = "jacocoAggregateReport";

    /** Creates the plugin; instantiated by Gradle. */
    public CoverageAggregatePlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(BasePlugin.class);
        project.getPluginManager().apply(JacocoPlugin.class);
        CoverageAggregateExtension extension = project.getExtensions().create(EXTENSION, CoverageAggregateExtension.class);
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        // Only the paths of the other projects are read, which isolated projects allow.
        List<String> modules = CoveragePlugin.modules(settings, project.getSubprojects().stream().map(each -> each.getIsolated().getPath()).toList());
        if (modules.isEmpty()) {
            throw new GradleException(REPORT + " has no module to report: this project has none below it, or " + settings.name("coverage.modules") + " and "
                    + settings.name("coverage.excludedModules") + " leave none");
        }
        FileCollection data = CoveragePlugin.taken(project, "aggregatedCoverageData", ModuleOutputs.COVERAGE_DATA, modules);
        FileCollection folders = CoveragePlugin.taken(project, "aggregatedCoverageFolders", ModuleOutputs.COVERAGE_FOLDER, modules);
        FileCollection classes = CoveragePlugin.taken(project, "aggregatedCoverageClasses", ModuleOutputs.COVERAGE_CLASSES, modules);
        FileCollection sources = CoveragePlugin.taken(project, "aggregatedCoverageSources", ModuleOutputs.COVERAGE_SOURCES, modules);
        FileCollection tests = CoveragePlugin.taken(project, "aggregatedTestTasks", ModuleOutputs.TEST_TASKS, modules);
        project.getTasks().register(REPORT, JacocoReport.class, report -> {
            report.setGroup("verification");
            report.setDescription("Reports the line and branch coverage of all modules from every execution data file there is.");
            // Taking the data brings the markers of the modules into the build, which turns their agents on.
            report.dependsOn(data, folders);
            report.mustRunAfter(tests);
            report.getExecutionData().from(CoveragePlugin.executionFiles(data), CoveragePlugin.executionFiles(folders), extension.getExecutionData());
            report.getClassDirectories().from(classes);
            report.getSourceDirectories().from(sources);
            report.getReports().getXml().getRequired().set(true);
            report.getReports().getHtml().getRequired().set(true);
        });
    }
}
