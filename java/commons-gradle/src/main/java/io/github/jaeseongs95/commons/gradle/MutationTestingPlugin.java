// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import info.solidsoft.gradle.pitest.PitestPlugin;
import info.solidsoft.gradle.pitest.PitestPluginExtension;
import info.solidsoft.gradle.pitest.PitestTask;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.testing.Test;

/**
 * Mutation testing (PIT, <a href="https://github.com/szpak/gradle-pitest-plugin/blob/master/README.md">gradle-pitest-plugin</a>), which runs only when a build asks for the task
 * {@code pitest}: the plugin registers it without making it. The mutants of a module are run by the tests its suites run: those of {@code test} and, on a module of database tests, of
 * {@code databaseTest}, less the tags no suite of the module runs.
 * <ul>
 * <li>The mutated classes are the module's own and those of every module of this build its tests run (the project components of the test runtime class path), and their sources are given so
 * that the report shows them.</li>
 * <li>A mutant JVM (a minion) is started by the PIT JVM of the task and inherits its environment, which is isolated as a test JVM's is ({@link TestIsolation}). A system property is not
 * inherited, so the minion gets, as JVM arguments, the system properties, JVM arguments and argument providers of the suites (less the JaCoCo agent), with the isolated folders of this
 * task in place of theirs, and the heap of a test JVM.</li>
 * <li>On the database the minions run one at a time (one database, one test class after the other), on the lane of {@code databaseTest}; elsewhere two at a time.</li>
 * <li>{@code -Ppitest.targetClasses} and {@code -Ppitest.targetTests} (comma separated globs) narrow what is mutated and which tests run, and {@code -Ppitest.features} names PIT features
 * (such as {@code +EXPORT}).</li>
 * <li>{@code <prefix>.pitest.classes} (comma separated globs, {@code <prefix>} is {@code commons.propertyPrefix}) names what a run mutates and tests when the command line does not, and
 * {@code <prefix>.pitest.excludedTags} the tags that no mutant run takes (measurements, tests of a built distribution, paid calls). Without the former the PIT plugin takes the
 * project's group.</li>
 * <li>The configured version catalog (by default {@code libs}) of the build states the versions {@code pit} and {@code pitJunit5}.</li>
 * </ul>
 * The reports are build/reports/pitest (mutations.xml and HTML, no time stamp folder).
 */
public abstract class MutationTestingPlugin implements Plugin<Project> {
    /** A JVM writes a pipe in the native encoding (stdout.encoding, not UTF-8 on some Windows locales) and Gradle reads it as UTF-8, so the output of the PIT JVM and of the minions is UTF-8 on every system. */
    private static final List<String> UTF_8_OUTPUT = List.of("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8");

    /** Creates the plugin; instantiated by Gradle. */
    public MutationTestingPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaConventionsPlugin.class);
        project.getPluginManager().apply(PitestPlugin.class);
        TestSuites suites = project.getExtensions().getByType(TestSuites.class);
        PitestPluginExtension pitest = project.getExtensions().getByType(PitestPluginExtension.class);
        configure(project, pitest);
        // Guards memory: every thread is one more minion JVM with the heap of a test JVM.
        pitest.getThreads().set(2);
        pitest.getJvmArgs().set(project.getProviders().provider(() -> minionArguments(project)));
        project.getTasks().withType(PitestTask.class).configureEach(task -> {
            TestIsolation.isolate(project, task, suites.getPrivateTemporaryFolder());
            task.notCompatibleWithConfigurationCache("PIT resolves its own class paths and runs the mutants when the task runs");
            task.getInputs().files(suites.getReads()).withPropertyName("suiteReads");
            FileCollection classes = ofTestedModules(project, ModuleOutputs.MAIN_CLASSES);
            task.getMutableCodePaths().from(classes);
            task.getAdditionalClasspath().from(classes);
            task.getSourceDirs().from(ofTestedModules(project, ModuleOutputs.MAIN_SOURCES));
        });
        project.getPluginManager().withPlugin(DatabaseTestsPlugin.ID, _ -> {
            pitest.getThreads().set(1);
            DatabaseTestsExtension database = project.getExtensions().getByType(DatabaseTestsExtension.class);
            project.getTasks().withType(PitestTask.class).configureEach(database::holdForSuite);
        });
    }

    private static void configure(Project project, PitestPluginExtension pitest) {
        ProviderFactory providers = project.getProviders();
        VersionCatalog libs = JavaConventionsPlugin.catalog(project);
        pitest.getPitestVersion().set(version(libs, "pit"));
        pitest.getJunit5PluginVersion().set(version(libs, "pitJunit5"));
        // The launcher is on the test runtime class path of every module (JavaConventionsPlugin); looking its version up would resolve the tests' dependencies in every build.
        pitest.getAddJUnitPlatformLauncher().set(false);
        ConsumerSettings settings = new ConsumerSettings(providers);
        Provider<List<String>> classes = list(providers, settings.name("pitest.classes"));
        pitest.getTargetClasses().set(list(providers, "pitest.targetClasses").orElse(classes));
        pitest.getTargetTests().set(list(providers, "pitest.targetTests").orElse(classes));
        // The tags every suite of a module leaves out. The database tests are run: a module on a database proves much of its logic there.
        List<String> excludedTags = new ArrayList<>(settings.list("pitest.excludedTags", List.of()));
        excludedTags.add(DatabaseTestsPlugin.DBMS_TAG);
        pitest.getExcludedGroups().set(excludedTags);
        pitest.getFeatures().set(list(providers, "pitest.features").orElse(List.of()));
        // For the checks of a run (which tests PIT found and what each covers): -Ppitest.verbosity=VERBOSE, -Ppitest.exportLineCoverage=true.
        Provider<String> verbosity = providers.gradleProperty("pitest.verbosity");
        if (verbosity.isPresent()) {
            pitest.getVerbosity().set(verbosity);
        }
        pitest.getExportLineCoverage().set(providers.gradleProperty("pitest.exportLineCoverage").map(Boolean::parseBoolean).orElse(false));
        pitest.getOutputFormats().set(List.of("XML", "HTML"));
        pitest.getTimestampedReports().set(false);
        // A module with no class of its own in the target is not a failure of the run; that every module a run aims at was mutated is checked over mutations.xml afterward.
        pitest.getFailWhenNoMutations().set(false);
        // The class path goes to PIT in a file, not on its command line (a Windows command line holds 32 767 characters).
        pitest.getUseClasspathFile().set(true);
        pitest.getMainProcessJvmArgs().set(UTF_8_OUTPUT);
    }

    private static String version(VersionCatalog libs, String alias) {
        return libs.findVersion(alias).orElseThrow(() -> new IllegalStateException("Version catalog '" + libs.getName() + "' has no version " + alias)).getRequiredVersion();
    }

    private static Provider<List<String>> list(ProviderFactory providers, String property) {
        return providers.gradleProperty(property).map(value -> Stream.of(value.split(",")).map(String::strip).filter(name -> !name.isEmpty()).toList());
    }

    /** An output of the other modules of this build that are on the test runtime class path of this one, selected from their {@code runtimeElements} secondary variants. */
    private static FileCollection ofTestedModules(Project project, String kind) {
        String own = project.getPath();
        return project.getConfigurations().getByName("testRuntimeClasspath").getIncoming().artifactView(view -> {
            view.lenient(true);
            view.componentFilter(component -> component instanceof ProjectComponentIdentifier module && !module.getProjectPath().equals(own));
            view.attributes(attributes -> attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, project.getObjects().named(LibraryElements.class, kind)));
        }).getFiles();
    }

    /** What the JVM of a mutant is given, read when PIT starts: the suites' own arguments with this task's isolated folders. */
    private static List<String> minionArguments(Project project) {
        Map<String, String> ownFolders = TestIsolation.systemProperties(project, PitestPlugin.PITEST_TASK_NAME);
        Set<String> arguments = new LinkedHashSet<>();
        arguments.add("-Xmx" + HeapSizes.of(project.getProviders()).test().get());
        arguments.addAll(UTF_8_OUTPUT);
        for (Test test : project.getTasks().withType(Test.class).named(TestSuites::isSuite)) {
            test.getSystemProperties().forEach((property, value) -> {
                if (!ownFolders.containsKey(property)) {
                    arguments.add("-D" + property + "=" + value);
                }
            });
            arguments.addAll(test.getJvmArgs());
            test.getJvmArgumentProviders().forEach(provider -> provider.asArguments().forEach(arguments::add));
        }
        ownFolders.forEach((property, value) -> arguments.add("-D" + property + "=" + value));
        // JaCoCo's agent would measure the mutants; Mockito's is needed by the tests that kill them.
        arguments.removeIf(argument -> argument.startsWith("-javaagent:") && !MockitoAgent.isArgument(argument));
        return List.copyOf(arguments);
    }
}
