// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.List;
import java.util.concurrent.Callable;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.MinimalExternalModuleDependency;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.jvm.toolchain.JavaLanguageVersion;

/**
 * What every module of the build has in common: a configurable Java toolchain (Java 25 by default), the BOMs that give its libraries their versions, the compiler options and the JVM options
 * of its tests, which run in a random order ({@link RandomTestOrder}). It is a bundle: it applies {@code heap-ledger}, {@code requested-poms}, {@code test-isolation}, {@code coverage} and
 * {@code compiler-checks}, each of which a build can also apply alone. A module applies it in its {@code plugins} block, after {@code java} or {@code java-library} and with
 * {@code java-test-fixtures} when it has fixtures.
 *
 * <p>The version catalog of the build (named {@code libs} by default) states the aliases, which the consumer names with these properties ({@code <prefix>} is {@code commons.propertyPrefix}), each a
 * comma-separated list unless noted:
 * <ul>
 * <li>{@code <prefix>.java.version}: the Java toolchain language version (integer), by default {@code 25}.</li>
 * <li>{@code <prefix>.java.release}: the {@code --release} of every compile task, none by default.</li>
 * <li>{@code <prefix>.java.compilerArgs}: further compiler arguments, separated by spaces.</li>
 * <li>{@code <prefix>.java.lombok}, {@code .java.junit}, {@code .java.jspecify}: {@code false} leaves out that default dependency.</li>
 * <li>{@code <prefix>.java.versionCatalog}: the Gradle version catalog name, by default {@code libs}.</li>
 * <li>{@code <prefix>.java.platforms}: the BOMs every module applies, by default {@code spring-boot-bom}; the first one also gives the annotation processors their versions.</li>
 * <li>{@code <prefix>.java.compileOnly}: libraries read only when compiling, by default {@code checker-qual}.</li>
 * <li>{@code <prefix>.java.constraints}: constraints as {@code configuration:alias} entries, none by default; {@code <prefix>.java.because.<alias>} states the reason of one.</li>
 * <li>{@code <prefix>.test.timeZone}: the zone of the test JVMs, by default {@code UTC}.</li>
 * <li>{@code <prefix>.test.seed}: runs the random test order of that seed again.</li>
 * <li>{@code <prefix>.test.concurrentClasses}: {@code processors} or a number of threads that run test classes at the same time ({@link ConcurrentClasses}), none by default.</li>
 * <li>{@code <prefix>.test.measurementTasks}: Test tasks that measure and so keep the processors of the machine, none by default.</li>
 * </ul>
 */
public abstract class JavaConventionsPlugin implements Plugin<Project> {
    private static final String TEST_FIXTURES_PLUGIN = "java-test-fixtures";

    /** The id under which this plugin is registered. */
    static final String ID = "io.github.jaeseongs95.commons.java-conventions";

    /** Creates the plugin; instantiated by Gradle. */
    public JavaConventionsPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        // The ledger first, then the isolation: a task's folders are then prepared before it waits for heap, as their first actions are added in reverse.
        project.getPluginManager().apply(HeapLedgerPlugin.class);
        project.getPluginManager().apply(RequestedPomsPlugin.class);
        project.getExtensions().getByType(JavaPluginExtension.class).getToolchain().getLanguageVersion().set(JavaLanguageVersion.of(javaVersion(project)));
        project.getPluginManager().apply(TestIsolationPlugin.class);
        dependencies(project);
        compilation(project);
        tests(project);
        project.getPluginManager().apply(CoveragePlugin.class);
        project.getPluginManager().apply(CompilerChecksPlugin.class);
    }

    private static void dependencies(Project project) {
        VersionCatalog libs = catalog(project);
        DependencyHandler dependencies = project.getDependencies();
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        List<String> platforms = settings.list("java.platforms", List.of("spring-boot-bom"));
        List<String> compileOnlyLibraries = settings.list("java.compileOnly", List.of("checker-qual"));
        boolean lombok = settings.flag("java.lombok", true);
        boolean jspecify = settings.flag("java.jspecify", true);
        platforms(dependencies, libs, platforms, JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME);
        constraints(dependencies, libs, settings);
        if (settings.flag("java.junit", true)) {
            dependencies.add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, "org.junit.jupiter:junit-jupiter");
            dependencies.add(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME, "org.junit.platform:junit-platform-launcher");
        }
        for (String compileOnly : List.of(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME)) {
            // The nullness annotations of the code an override fills in (JSpecify, which Spring's own API uses): only read when compiling, so no module ships them.
            if (jspecify) {
                dependencies.add(compileOnly, "org.jspecify:jspecify");
            }
            // Such as checker-qual, whose @Untainted marks a parameter that takes SQL text of the program, never of a user. Only read when compiling.
            compileOnlyLibraries.forEach(alias -> dependencies.add(compileOnly, library(libs, alias)));
        }
        // Lombok writes the constructors, accessors and loggers a class declares by annotation while it compiles (lombok.config); at run time nothing of it is needed, so no module ships it.
        if (lombok) {
            lombok(dependencies, libs, platforms, JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME);
            lombok(dependencies, libs, platforms, JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.TEST_ANNOTATION_PROCESSOR_CONFIGURATION_NAME);
        }
        // The fixtures of a module are a source set of their own whose configurations do not extend implementation, so the BOMs do not reach them unless they are put there too:
        // https://docs.gradle.org/current/userguide/java_testing.html#sec:java_test_fixtures
        project.getPluginManager().withPlugin(TEST_FIXTURES_PLUGIN, _ -> {
            platforms(dependencies, libs, platforms, "testFixturesImplementation");
            if (jspecify) {
                dependencies.add("testFixturesCompileOnly", "org.jspecify:jspecify");
            }
            compileOnlyLibraries.forEach(alias -> dependencies.add("testFixturesCompileOnly", library(libs, alias)));
            if (lombok) {
                lombok(dependencies, libs, platforms, "testFixturesCompileOnly", "testFixturesAnnotationProcessor");
            }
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
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        Integer release = settings.property("java.release").isPresent() ? settings.positiveInt("java.release", 25) : null;
        List<String> added = settings.words("java.compilerArgs");
        File lombokConfig = new File(project.getRootDir(), "lombok.config");
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> {
            compile.getOptions().setEncoding("UTF-8");
            // Lombok reads this file by itself, so Gradle is told that the classes depend on it. A build without the file has no input here, and one that adds or removes it compiles again.
            compile.getInputs().files(lombokConfig).withPropertyName("lombokConfig").withPathSensitivity(PathSensitivity.NONE);
            if (release != null) {
                compile.getOptions().getRelease().set(release);
            }
            // Without "processing" (CheckCompilerWarningsTask holds this one exception): with an annotation processor on the path, that category warns of every annotation the processor does
            // not claim (those of the frameworks), and Lombok claims only its own.
            // -parameters: preserves parameter names in bytecode for reflection-based frameworks (such as Spring Data JDBC @Query parameters and Jakarta Validation). The Boot plugin
            // sets this flag for the modules that have it; a plain library gets it here.
            compile.getOptions().getCompilerArgs().addAll(List.of("-Xlint:all,-processing", "-Werror", "-parameters"));
            compile.getOptions().getCompilerArgs().addAll(added);
        });
    }

    private static void tests(Project project) {
        ProviderFactory providers = project.getProviders();
        HeapSizes sizes = HeapSizes.of(providers);
        Provider<TestSummaryService> summary = project.getGradle().getSharedServices().registerIfAbsent("testSummaryService", TestSummaryService.class, _ -> { });
        ConsumerSettings settings = new ConsumerSettings(providers);
        List<String> measurementTasks = settings.list("test.measurementTasks", List.of());
        boolean failFast = settings.flag("test.failFast", false);
        String timeZone = settings.property("test.timeZone").getOrElse("UTC");
        String concurrent = settings.property("test.concurrentClasses").getOrNull();
        Integer threads = concurrent == null || "processors".equals(concurrent) ? null : settings.positiveInt("test.concurrentClasses", 1);
        project.getTasks().withType(Test.class).configureEach(test -> {
            test.useJUnitPlatform();
            RandomTestOrder.apply(project, test);
            // One zone and one encoding on every machine, so that a test does not pass by where it ran.
            test.jvmArgs("-Duser.timezone=" + timeZone, "-Dfile.encoding=UTF-8");
            if (threads != null) {
                ConcurrentClasses.fixed(test, threads);
            } else if (concurrent != null) {
                ConcurrentClasses.perProcessor(test);
            }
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
    }
}
