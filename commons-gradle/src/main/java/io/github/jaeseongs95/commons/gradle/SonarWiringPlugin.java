// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ResolvableConfiguration;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.Usage;
import org.gradle.api.file.RegularFile;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Delete;
import org.gradle.testing.jacoco.tasks.JacocoReport;
import org.sonarqube.gradle.SonarExtension;
import org.sonarqube.gradle.SonarTask;

/**
 * The Sonar analysis of the root project, with build-logic in it: the coverage report of the build logic, the properties that add it to what the
 * <a href="https://docs.sonarsource.com/sonarqube-server/latest/analyzing-source-code/scanners/sonarscanner-for-gradle/">scanner's Gradle plugin</a> computes, and the check of
 * {@link CheckBuildLogicCoverageTask}. The root project applies it. The build has its build logic as an included build named {@code build-logic}, and a module whose test source set
 * compiles the tests of that build logic, named by the Gradle property {@code <prefix>.sonar.buildLogicTestsModule} ({@code <prefix>} is {@code commons.propertyPrefix}; the property
 * is required). Of the other projects only the paths are read.
 */
public abstract class SonarWiringPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        String testsModule = settings.property("sonar.buildLogicTestsModule").getOrNull();
        if (testsModule == null) {
            throw new GradleException("The Sonar wiring needs -P" + settings.name("sonar.buildLogicTestsModule") + "=<path of the module whose tests are those of build-logic>");
        }
        for (String plugin : List.of("base", "jacoco", "jvm-ecosystem", "org.sonarqube")) {
            project.getPluginManager().apply(plugin);
        }
        var layout = project.getLayout();
        var tasks = project.getTasks();
        File mainSources = layout.getProjectDirectory().dir("build-logic/src/main/java").getAsFile();
        File testSources = layout.getProjectDirectory().dir("build-logic/src/test/java").getAsFile();

        // build-logic is an included build, not a subproject. Its real classes are also used by the tests of that module, so this report consumes the same exec files as the module reports. The
        // classes are asked for by the coordinates of the included build.
        NamedDomainObjectProvider<ResolvableConfiguration> classes = ModuleOutputs.classes(project, "buildLogicClasses");
        project.getDependencies().add("buildLogicClassesModules", project.getGroup() + ":build-logic");
        List<String> modules = project.getSubprojects().stream().map(Project::getPath).toList();
        var coverageData = ModuleOutputs.take(project, "allCoverageData", ModuleOutputs.COVERAGE_DATA, modules);
        var coverageTasks = ModuleOutputs.take(project, "allCoverageTasks", ModuleOutputs.COVERAGE_TASKS, modules);
        Provider<RegularFile> reportFile = layout.getBuildDirectory().file("reports/jacoco/buildLogic/buildLogic.xml");

        // The report task skips without execution data and leaves the file of an earlier run: delete it first, so that the file that exists after this task is this run's, and a run that did
        // not write it has none (checkBuildLogicCoverage, below, fails on a missing file).
        var cleanReport = tasks.register("cleanBuildLogicReport", Delete.class, task -> {
            task.setDescription("Deletes the build-logic coverage report of an earlier run, so that the report after jacocoBuildLogicReport is this run's or none.");
            task.delete(reportFile);
        });
        var report = tasks.register("jacocoBuildLogicReport", JacocoReport.class, task -> {
            task.setDescription("Reports the coverage of build-logic's classes from the execution data of the tests of " + testsModule + ".");
            // Taking the data of every module turns their JaCoCo agents on (Coverage).
            task.dependsOn(cleanReport, coverageData.get());
            task.getClassDirectories().from(classes);
            task.getSourceDirectories().from(mainSources);
            task.getExecutionData().from(JavaConventionsPlugin.executionFiles(coverageData.get()));
            task.mustRunAfter(coverageTasks.get());
            task.getReports().getXml().getRequired().set(true);
            task.getReports().getXml().getOutputLocation().set(reportFile);
        });

        var testClasses = ModuleOutputs.take(project, "buildLogicTestClasses", ModuleOutputs.TEST_CLASSES, List.of(testsModule));
        var libraries = libraries(project);
        // The java root owns these files; their paths would be outside that module. Explicit binary inputs also let the scanner resolve the classes without indexing them twice.
        project.getExtensions().getByType(SonarExtension.class).properties(properties -> {
            // Added to what the scanner's plugin has put there for the root project: the build scripts and .github.
            List<Object> sources = new ArrayList<>((Collection<?>) properties.getProperties().get(BuildLogicCoverageCheck.SOURCES));
            sources.add(mainSources);
            properties.property(BuildLogicCoverageCheck.SOURCES, sources);
            properties.property(BuildLogicCoverageCheck.TESTS, testSources);
            properties.property("sonar.java.binaries", classes.get());
            properties.property("sonar.java.libraries", libraries.get());
            properties.property("sonar.java.test.libraries", libraries.get());
            properties.property("sonar.java.test.binaries", testClasses.get());
            properties.property(BuildLogicCoverageCheck.XML_REPORT_PATHS, reportFile.get().getAsFile());
        });

        tasks.named("sonarResolver", task -> task.mustRunAfter(report, testClasses.get()));
        var reports = modules.stream().map(path -> path + ":jacocoTestReport").toList();
        tasks.named("sonar", task -> task.mustRunAfter(reports, report));
        // build-logic dropped out of the Sonar analysis and its coverage unnoticed once, because no build step looked. This check reads what the scanner is given: the properties the sonar task
        // computes (the sonar blocks of every module, then -Dsonar.* on the command line, the same map the scanner task reads when it runs), not the values the block above was written from, and
        // the report that jacocoBuildLogicReport wrote in this run. sonar.sources, sonar.tests and xmlReportPaths must name build-logic, and the report must hold every main source of it.
        // The task reads the sonar task's property map when it runs. The configuration cache cannot store that map (it resolves the module classpaths while writing), so a build that runs this
        // task runs without the cache, as one that runs the license tasks does; the resolver tasks below resolve those classpaths first, which the map needs. `sonar` and `check` depend on it,
        // so a Sonar run or a check without the build-logic entries stops before the scanner or the end of the build. The report: the old file is deleted before jacocoBuildLogicReport
        // (cleanBuildLogicReport), which skips without execution data, so no earlier file stands in for this run's: without the test tasks the check fails on the missing file. Its logic and
        // cases are BuildLogicCoverageCheck and its test, a consumer's test holds the connections of its own root script.
        var check = tasks.register("checkBuildLogicCoverage", CheckBuildLogicCoverageTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when the properties the sonar task computes lack build-logic in sonar.sources, sonar.tests or xmlReportPaths, "
                    + "or the jacocoBuildLogicReport XML lacks a build-logic source.");
            task.dependsOn(report);
            task.dependsOn("sonarResolver", modules.stream().map(path -> path + ":sonarResolver").toList());
            task.getSonarProperties().putAll(tasks.named("sonar", SonarTask.class).flatMap(SonarTask::getProperties));
            task.notCompatibleWithConfigurationCache("reads the sonar task's computed properties");
            task.getProjectBaseDir().set(layout.getProjectDirectory());
            task.getMainSources().set(mainSources);
            task.getTestSources().set(testSources);
            // The file the report task writes, not the path the Sonar property names: the two must agree.
            task.getReport().set(reportFile);
        });
        tasks.named("check", task -> task.dependsOn(check));
        // The scanner reads the modules' coverage reports: with the data of every module among what it depends on, no way of running it leaves the agents off.
        tasks.named("sonar", task -> task.dependsOn(check, coverageData.get()));
    }

    /** The scanner needs the types the included build's sources and tests use: the Gradle API, the PIT plugin and JUnit. */
    private static NamedDomainObjectProvider<ResolvableConfiguration> libraries(Project project) {
        var declared = project.getConfigurations().dependencyScope("buildLogicLibraries");
        var files = project.getConfigurations().resolvable("buildLogicLibraryFiles", configuration -> {
            configuration.extendsFrom(declared.get());
            var objects = project.getObjects();
            configuration.attributes(attributes -> {
                attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_API));
                attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY));
            });
        });
        DependencyHandler dependencies = project.getDependencies();
        dependencies.add("buildLogicLibraries", dependencies.gradleApi());
        for (String bom : new ConsumerSettings(project.getProviders()).list("java.platforms", List.of("spring-boot-bom"))) {
            dependencies.add("buildLogicLibraries", dependencies.platform(JavaConventionsPlugin.library(JavaConventionsPlugin.catalog(project), bom)));
        }
        dependencies.add("buildLogicLibraries", "org.junit.jupiter:junit-jupiter");
        return files;
    }
}
