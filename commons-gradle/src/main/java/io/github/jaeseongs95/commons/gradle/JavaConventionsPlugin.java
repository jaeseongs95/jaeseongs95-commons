// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.MinimalExternalModuleDependency;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.artifacts.type.ArtifactTypeDefinition;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.testing.jacoco.plugins.JacocoPlugin;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;
import org.gradle.testing.jacoco.tasks.JacocoReport;
import org.gradle.testing.jacoco.tasks.JacocoReportBase;

/**
 * What every module of the build has in common: a configurable Java toolchain (Java 25 by default), the BOMs that give its libraries their versions, the compiler options, the isolation and the JVM options of its tests, the coverage
 * data, the checks of its declared versions and compiler options, and of the POMs an IDE import also asks for ({@link RequestedPomsPlugin}). A module applies it in its {@code plugins} block, after {@code java} or {@code java-library} and with
 * {@code java-test-fixtures} when it has fixtures.
 *
 * <p>The version catalog of the build (named {@code libs} by default) states the aliases, which the consumer names with these properties ({@code <prefix>} is {@code commons.propertyPrefix}), each a
 * comma-separated list unless noted:
 * <ul>
 * <li>{@code <prefix>.java.version}: the Java toolchain language version (integer), by default {@code 25}.</li>
 * <li>{@code <prefix>.java.versionCatalog}: the Gradle version catalog name, by default {@code libs}.</li>
 * <li>{@code <prefix>.java.platforms}: the BOMs every module applies, by default {@code spring-boot-bom}; the first one also gives the annotation processors their versions.</li>
 * <li>{@code <prefix>.java.compileOnly}: libraries read only when compiling, by default {@code checker-qual}.</li>
 * <li>{@code <prefix>.java.constraints}: constraints as {@code configuration:alias} entries, none by default; {@code <prefix>.java.because.<alias>} states the reason of one.</li>
 * <li>{@code <prefix>.test.measurementTasks}: Test tasks that measure and so keep the processors of the machine, none by default.</li>
 * <li>{@code <prefix>.coverage.modules}: comma-separated project paths whose coverage data is aggregated into each module's JaCoCo report; when unset, only this project's own coverage data is used.</li>
 * <li>{@code <prefix>.coverage.excludedModules}: comma-separated project paths excluded from coverage aggregation.</li>
 * </ul>
 */
public abstract class JavaConventionsPlugin implements Plugin<Project> {
    private static final String TEST_FIXTURES_PLUGIN = "java-test-fixtures";
    private static final List<String> CLASS_PATHS = List.of("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath", "annotationProcessor", "testAnnotationProcessor");

    /** Creates the plugin; instantiated by Gradle. */
    public JavaConventionsPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        project.getPluginManager().apply(JacocoPlugin.class);
        project.getPluginManager().apply(HeapLedgerPlugin.class);
        project.getPluginManager().apply(RequestedPomsPlugin.class);
        project.getExtensions().getByType(JavaPluginExtension.class).getToolchain().getLanguageVersion().set(JavaLanguageVersion.of(javaVersion(project)));
        TestSuites suites = project.getExtensions().create(TestSuites.NAME, TestSuites.class, project);
        suites.getPrivateTemporaryFolder().convention(false);
        dependencies(project);
        compilation(project);
        tests(project, suites);
        Coverage.wire(project);
        coverageData(project, suites);
        classFolders(project);
        checks(project);
    }

    private static void dependencies(Project project) {
        VersionCatalog libs = catalog(project);
        DependencyHandler dependencies = project.getDependencies();
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        List<String> platforms = settings.list("java.platforms", List.of("spring-boot-bom"));
        List<String> compileOnlyLibraries = settings.list("java.compileOnly", List.of("checker-qual"));
        platforms(dependencies, libs, platforms, JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME);
        constraints(dependencies, libs, settings);
        dependencies.add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, "org.junit.jupiter:junit-jupiter");
        dependencies.add(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME, "org.junit.platform:junit-platform-launcher");
        for (String compileOnly : List.of(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME)) {
            // The nullness annotations of the code an override fills in (JSpecify, which Spring's own API uses): only read when compiling, so no module ships them.
            dependencies.add(compileOnly, "org.jspecify:jspecify");
            // Such as checker-qual, whose @Untainted marks a parameter that takes SQL text of the program, never of a user. Only read when compiling.
            compileOnlyLibraries.forEach(alias -> dependencies.add(compileOnly, library(libs, alias)));
        }
        // Lombok writes the constructors, accessors and loggers a class declares by annotation while it compiles (lombok.config); at run time nothing of it is needed, so no module ships it.
        lombok(dependencies, libs, platforms, JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME);
        lombok(dependencies, libs, platforms, JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.TEST_ANNOTATION_PROCESSOR_CONFIGURATION_NAME);
        // The fixtures of a module are a source set of their own whose configurations do not extend implementation, so the BOMs do not reach them unless they are put there too:
        // https://docs.gradle.org/current/userguide/java_testing.html#sec:java_test_fixtures
        project.getPluginManager().withPlugin(TEST_FIXTURES_PLUGIN, _ -> {
            platforms(dependencies, libs, platforms, "testFixturesImplementation");
            dependencies.add("testFixturesCompileOnly", "org.jspecify:jspecify");
            compileOnlyLibraries.forEach(alias -> dependencies.add("testFixturesCompileOnly", library(libs, alias)));
            lombok(dependencies, libs, platforms, "testFixturesCompileOnly", "testFixturesAnnotationProcessor");
        });
    }

    private static void constraints(DependencyHandler dependencies, VersionCatalog libs, ConsumerSettings settings) {
        String property = settings.name("java.constraints");
        for (String entry : settings.list("java.constraints", List.of())) {
            int colon = entry.indexOf(':');
            if (colon <= 0) {
                throw new GradleException(property + " lists entries as configuration:alias, not '" + entry + "'");
            }
            String configuration = entry.substring(0, colon);
            String alias = entry.substring(colon + 1);
            Provider<String> reason = settings.property("java.because." + alias);
            dependencies.getConstraints().addProvider(configuration, library(libs, alias), constraint -> {
                if (reason.isPresent()) {
                    constraint.because(reason.get());
                }
            });
        }
    }

    private static void platforms(DependencyHandler dependencies, VersionCatalog libs, List<String> platforms, String configuration) {
        for (String bom : platforms) {
            dependencies.add(configuration, dependencies.platform(library(libs, bom)));
        }
    }

    private static void lombok(DependencyHandler dependencies, VersionCatalog libs, List<String> platforms, String compileOnly, String annotationProcessor) {
        dependencies.add(compileOnly, "org.projectlombok:lombok");
        if (!platforms.isEmpty()) {
            dependencies.add(annotationProcessor, dependencies.platform(library(libs, platforms.getFirst())));
        }
        dependencies.add(annotationProcessor, "org.projectlombok:lombok");
    }

    /** The configured Java toolchain language version ({@code <prefix>.java.version}), defaulting to 25. */
    static int javaVersion(Project project) {
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        String propertyName = settings.name("java.version");
        String raw = settings.property("java.version").getOrNull();
        if (raw == null || raw.isBlank()) {
            return 25;
        }
        try {
            int parsed = Integer.parseInt(raw.strip());
            if (parsed < 1) {
                throw new GradleException(propertyName + " must be a positive integer, not '" + raw + "'");
            }
            return parsed;
        } catch (NumberFormatException notANumber) {
            throw new GradleException(propertyName + " must be a positive integer, not '" + raw + "'", notANumber);
        }
    }

    /** The version catalog of the build ({@code <prefix>.java.versionCatalog}, defaulting to {@code libs}). */
    static VersionCatalog catalog(Project project) {
        String name = new ConsumerSettings(project.getProviders()).property("java.versionCatalog").getOrElse("libs");
        return project.getExtensions().getByType(VersionCatalogsExtension.class).named(name);
    }

    static Provider<MinimalExternalModuleDependency> library(VersionCatalog libs, String alias) {
        String source = "libs".equals(libs.getName()) ? "gradle/libs.versions.toml" : "version catalog '" + libs.getName() + "'";
        return libs.findLibrary(alias).orElseThrow(() -> new IllegalStateException(source + " has no library " + alias));
    }

    private static void compilation(Project project) {
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> {
            compile.getOptions().setEncoding("UTF-8");
            // Without "processing" (CheckCompilerWarningsTask holds this one exception): with an annotation processor on the path, that category warns of every annotation the processor does
            // not claim (those of the frameworks), and Lombok claims only its own.
            // -parameters: preserves parameter names in bytecode for reflection-based frameworks (such as Spring Data JDBC @Query parameters and Jakarta Validation). The Boot plugin
            // sets this flag for the modules that have it; a plain library gets it here.
            compile.getOptions().getCompilerArgs().addAll(List.of("-Xlint:all,-processing", "-Werror", "-parameters"));
        });
    }

    private static void tests(Project project, TestSuites suites) {
        ProviderFactory providers = project.getProviders();
        HeapSizes sizes = HeapSizes.of(providers);
        Provider<TestSummaryService> summary = project.getGradle().getSharedServices().registerIfAbsent("testSummaryService", TestSummaryService.class, _ -> { });
        ConsumerSettings settings = new ConsumerSettings(providers);
        List<String> measurementTasks = settings.list("test.measurementTasks", List.of());
        boolean failFast = settings.property("test.failFast").map(Boolean::parseBoolean).getOrElse(false);
        Provider<Boolean> openTemporaryFolder = providers.provider(() -> false);
        project.getTasks().withType(Test.class).configureEach(test -> {
            test.useJUnitPlatform();
            boolean suite = TestSuites.isSuite(TestSuites.suiteOf(test.getName()));
            TestIsolation.isolate(project, test, suite ? suites.getPrivateTemporaryFolder() : openTemporaryFolder);
            // A test run is run again and not replayed from the build cache (org.gradle.caching): the tests start real processes and servers, use ports and the machine's databases,
            // and their point is that they ran here and now. https://docs.gradle.org/current/javadoc/org/gradle/api/tasks/TaskOutputs.html
            test.getOutputs().doNotCacheIf("a test run is run, not replayed: it starts processes and reads the machine", _ -> true);
            // The heap of a test JVM, when it is stated. The same value goes to the test JVM, so that a test checks the heap against what the build stated, not against a copy of it.
            if (sizes.stated().isPresent()) {
                test.setMaxHeapSize(sizes.stated().get());
                test.systemProperty(settings.name("test.statedHeap"), sizes.stated().get());
            }
            // -P<prefix>.test.cpus=<n> states the processors a test JVM sees; without it the JVM sees them all.
            Provider<String> processors = settings.property("test.cpus");
            if (processors.isPresent() && !measurementTasks.contains(test.getName())) {
                test.jvmArgs("-XX:ActiveProcessorCount=" + processors.get());
            }
            // The child JVMs a test starts with java itself get -Xmx from this property. The heap ledger counts two of them at once per test JVM, or the stated floor when that is more
            // (HeapLedgerPlugin).
            test.systemProperty(settings.name("test.childHeap"), sizes.child().get());
            // -P<prefix>.test.classOrder=reverse runs the classes of each shared server in the reverse order: a class that leaves state behind for the next one, on the server they share, fails
            // in one of the two orders.
            Provider<String> classOrder = settings.property("test.classOrder");
            if (classOrder.isPresent()) {
                test.systemProperty(settings.name("test.classOrder"), classOrder.get());
            }
            // Tests that start real processes use the same classes.
            test.getJvmArgumentProviders().add(new ClasspathArgument(settings.name("test.classpath"), project.files((Callable<?>) test::getClasspath)));
            test.getJvmArgumentProviders().add(MockitoAgent.on(project.files((Callable<?>) test::getClasspath)));
            test.setFailFast(failFast);
            test.usesService(summary);
            test.addTestListener(new TestSummaryService.Counter(test.getPath(), summary));
            test.testLogging(logging -> {
                logging.events("failed");
                logging.setExceptionFormat(TestExceptionFormat.FULL);
            });
        });
        suites.tasks().configureEach(test -> test.getInputs().files(suites.getReads()).withPropertyName("suiteReads"));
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
        ModuleOutputs.offer(project, "coverageTasks", ModuleOutputs.COVERAGE_TASKS, offered -> offered.getOutgoing().artifacts(files, artifact -> artifact.builtBy(suites.tasks())));

        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        List<String> candidates = settings.property("coverage.modules").isPresent()
                ? settings.list("coverage.modules", List.of())
                : List.of(project.getPath());
        Set<String> excluded = Set.copyOf(settings.list("coverage.excludedModules", List.of()));
        List<String> modules = candidates.stream().filter(path -> !excluded.contains(path)).toList();

        var data = ModuleOutputs.take(project, "allCoverageData", ModuleOutputs.COVERAGE_DATA, modules);
        var tasks = ModuleOutputs.take(project, "allCoverageTasks", ModuleOutputs.COVERAGE_TASKS, modules);
        FileCollection lenientData = data.get().getIncoming().artifactView(view -> view.lenient(true)).getFiles();
        FileCollection lenientTasks = tasks.get().getIncoming().artifactView(view -> view.lenient(true)).getFiles();
        project.getTasks().withType(JacocoReport.class).configureEach(report -> report.reports(reports -> reports.getXml().getRequired().set(true)));
        // Whichever report of a module is asked for, every module measures: its tests can run the classes of another.
        project.getTasks().withType(JacocoReportBase.class).configureEach(report -> report.dependsOn(lenientData));
        project.getTasks().named("jacocoTestReport", JacocoReport.class, report -> {
            report.getExecutionData().from(executionFiles(lenientData));
            report.mustRunAfter(lenientTasks);
        });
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
                main.getJava().getSrcDirs().forEach(variant::artifact);
            });
        });
    }

    private static void checks(Project project) {
        var versions = project.getTasks().register("checkManagedVersions", CheckManagedVersionsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when a dependency states a version although a BOM the module applies manages the library.");
            task.read(project, CLASS_PATHS);
        });
        project.getPluginManager().withPlugin(TEST_FIXTURES_PLUGIN,
                _ -> versions.configure(task -> task.read(project, List.of("testFixturesCompileClasspath", "testFixturesRuntimeClasspath", "testFixturesAnnotationProcessor"))));
        var warnings = project.getTasks().register("checkCompilerWarnings", CheckCompilerWarningsTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when a compile task of the module turns a warning of the compiler off.");
            task.read(project.getTasks().withType(JavaCompile.class));
        });
        project.getTasks().named("check", check -> check.dependsOn(versions, warnings));
    }
}
