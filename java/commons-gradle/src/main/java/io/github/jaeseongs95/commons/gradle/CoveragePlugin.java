// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.type.ArtifactTypeDefinition;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.testing.jacoco.plugins.JacocoPlugin;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;
import org.gradle.testing.jacoco.tasks.JacocoReport;
import org.gradle.testing.jacoco.tasks.JacocoReportBase;

/**
 * JaCoCo coverage of a module, measured when a build reads it ({@link Coverage}), and shared with the reports of the other modules ({@link ModuleOutputs}). The properties
 * {@code <prefix>.coverage.modules} (project paths whose data each report reads; this project alone when unset) and {@code <prefix>.coverage.excludedModules} choose the data. One report of
 * the whole build is that of {@code coverage-aggregate} ({@link CoverageAggregatePlugin}).
 */
public abstract class CoveragePlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public CoveragePlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        project.getPluginManager().apply(JacocoPlugin.class);
        TestSuites suites = TestSuites.of(project);
        Coverage.wire(project);
        coverageData(project, suites);
        aggregatedData(project);
        classFolders(project);
    }

    /**
     * A module's tests can run another module's production classes, so each module's report keeps its own classes and sources while reading execution data from the configured
     * {@code <prefix>.coverage.modules} list (or this project alone when unset). A report starts no test: it reads the data there is, that of the last run of a suite when this
     * build does not run it, and comes after the tests this build does run. Use a fresh checkout and select the intended test, databaseTest and jacocoTestReport tasks, because
     * old data cannot be told from the current run's. Missing files are allowed; optional measurement tasks are deliberately not read.
     */
    private static void coverageData(Project project, TestSuites suites) {
        Provider<List<File>> files = project.getProviders().provider(() -> suites.tasks().stream()
                .map(test -> test.getExtensions().getByType(JacocoTaskExtension.class).getDestinationFile())
                .filter(Objects::nonNull)
                .toList());
        // Taking the data brings the marker of the module into the build (Coverage).
        ModuleOutputs.offer(project, "coverageData", ModuleOutputs.COVERAGE_DATA,
                offered -> offered.getOutgoing().artifacts(files, artifact -> artifact.builtBy(project.getTasks().named(Coverage.MARKER))));

        List<String> modules = modules(new ConsumerSettings(project.getProviders()), List.of(project.getPath()));
        FileCollection lenientData = taken(project, "allCoverageData", ModuleOutputs.COVERAGE_DATA, modules);
        FileCollection lenientTasks = taken(project, "allCoverageTasks", ModuleOutputs.TEST_TASKS, modules);
        project.getTasks().withType(JacocoReport.class).configureEach(report -> report.reports(reports -> reports.getXml().getRequired().set(true)));
        // Whichever report of a module is asked for, every module measures: its tests can run the classes of another.
        project.getTasks().withType(JacocoReportBase.class).configureEach(report -> report.dependsOn(lenientData));
        project.getTasks().named("jacocoTestReport", JacocoReport.class, report -> {
            report.getExecutionData().from(executionFiles(lenientData));
            report.mustRunAfter(lenientTasks);
        });
    }

    /** The modules a report reads: {@code <prefix>.coverage.modules}, else {@code unset}, less {@code <prefix>.coverage.excludedModules}. */
    static List<String> modules(ConsumerSettings settings, List<String> unset) {
        Set<String> excluded = Set.copyOf(settings.list("coverage.excludedModules", List.of()));
        return settings.list("coverage.modules", unset).stream().filter(path -> !excluded.contains(path)).toList();
    }

    /** What the modules offer of one kind; a module that offers nothing of it is left out. */
    static FileCollection taken(Project project, String name, String kind, List<String> modules) {
        return ModuleOutputs.take(project, name, kind, modules).get().getIncoming().artifactView(view -> view.lenient(true)).getFiles();
    }

    /** What a report of the whole build takes of this module besides its execution data files. */
    private static void aggregatedData(Project project) {
        SourceSet main = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        var classes = project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class).flatMap(JavaCompile::getDestinationDirectory);
        ModuleOutputs.offer(project, "coverageFolder", ModuleOutputs.COVERAGE_FOLDER, offered -> offered.getOutgoing()
                .artifact(project.getLayout().getBuildDirectory().dir("jacoco"), artifact -> artifact.builtBy(project.getTasks().named(Coverage.MARKER))));
        ModuleOutputs.offer(project, "coverageClassFolders", ModuleOutputs.COVERAGE_CLASSES, offered -> offered.getOutgoing().artifact(classes));
        ModuleOutputs.offer(project, "coverageSourceFolders", ModuleOutputs.COVERAGE_SOURCES,
                offered -> main.getJava().getSrcDirs().forEach(folder -> offered.getOutgoing().artifact(folder)));
    }

    /**
     * The execution data files among those offered, a folder of them included.
     *
     * @param offered the file collection containing JaCoCo execution files or directories
     * @return file tree filtered to {@code .exec} files
     */
    public static FileTree executionFiles(FileCollection offered) {
        return offered.getAsFileTree().matching(files -> files.include("**/*.exec"));
    }

    private static void classFolders(Project project) {
        SourceSet main = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        ObjectFactory objects = project.getObjects();
        var classes = project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class).flatMap(JavaCompile::getDestinationDirectory);
        project.getConfigurations().named(JavaPlugin.RUNTIME_ELEMENTS_CONFIGURATION_NAME, runtimeElements -> {
            runtimeElements.getOutgoing().getVariants().create("commonsMainClasses", variant -> {
                variant.getAttributes().attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, ModuleOutputs.MAIN_CLASSES));
                variant.artifact(classes, artifact -> artifact.setType(ArtifactTypeDefinition.JVM_CLASS_DIRECTORY));
            });
            runtimeElements.getOutgoing().getVariants().create("commonsMainSources", variant -> {
                variant.getAttributes().attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, ModuleOutputs.MAIN_SOURCES));
                // The type says it is a folder: a publication of the java component leaves out a variant of folders, as it does that of the classes.
                main.getJava().getSrcDirs().forEach(folder -> variant.artifact(folder, artifact -> artifact.setType(ArtifactTypeDefinition.DIRECTORY_TYPE)));
            });
        });
    }
}
