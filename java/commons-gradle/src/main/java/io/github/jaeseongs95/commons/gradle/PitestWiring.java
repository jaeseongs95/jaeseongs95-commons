// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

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
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.testing.Test;

/** Everything that names a type of the PIT plugin, which is on the class path only of a build that brings it ({@link MutationTestingPlugin}). */
final class PitestWiring {
    /** A JVM writes a pipe in the native encoding (stdout.encoding, not UTF-8 on some Windows locales) and Gradle reads it as UTF-8, so the output of the PIT JVM and of the minions is UTF-8 on every system. */
    private static final List<String> UTF_8_OUTPUT = List.of("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8");

    private PitestWiring() {
    }

    static void wire(Project project, MutationTestingExtension extension) {
        project.getPluginManager().apply(PitestPlugin.class);
        TestSuites suites = TestSuites.of(project);
        PitestPluginExtension pitest = project.getExtensions().getByType(PitestPluginExtension.class);
        configure(project, pitest, extension);
        // A version the catalog does not state fails the configuration of the build, not the resolution of the mutation run.
        project.afterEvaluate(_ -> {
            extension.getPitestVersion().get();
            extension.getJunit5PluginVersion().get();
        });
        // The conventions put the JUnit launcher on every test runtime class path; looking its version up would resolve the tests' dependencies in every build.
        project.getPluginManager().withPlugin(JavaConventionsPlugin.ID, _ -> {
            if (new ConsumerSettings(project.getProviders()).flag("java.junit", true)) {
                pitest.getAddJUnitPlatformLauncher().set(false);
            }
        });
        pitest.getJvmArgs().set(project.getProviders().provider(() -> minionArguments(project, extension)));
        project.getTasks().withType(PitestTask.class).configureEach(task -> {
            TestIsolation.isolate(project, task, suites.getPrivateTemporaryFolder());
            HeapSizes sizes = HeapSizes.of(project.getProviders());
            HeapLedgerPlugin.claim(task, claim(sizes));
            task.notCompatibleWithConfigurationCache("PIT resolves its own class paths and runs the mutants when the task runs");
            task.getInputs().files(suites.getReads()).withPropertyName("suiteReads");
            FileCollection classes = ofTestedModules(project, ModuleOutputs.MAIN_CLASSES);
            task.getMutableCodePaths().from(classes);
            task.getAdditionalClasspath().from(classes);
            task.getSourceDirs().from(ofTestedModules(project, ModuleOutputs.MAIN_SOURCES));
        });
        project.getPluginManager().withPlugin(DatabaseTestsPlugin.ID, _ -> {
            DatabaseTestsExtension database = project.getExtensions().getByType(DatabaseTestsExtension.class);
            project.getTasks().withType(PitestTask.class).configureEach(database::holdForSuite);
        });
    }

    /** What a PIT task reserves from the heap ledger: its own JVM and, for each thread, a minion with the child JVMs that a test of it may start. */
    static HeapLedgerPlugin.HeapClaim claim(HeapSizes sizes) {
        return new PitClaim(sizes.exec().get(), sizes.test().get(), sizes.child().get(), sizes.childrenFloorMiB());
    }

    private record PitClaim(String execHeap, String testHeap, String childHeap, long childrenFloorMiB) implements HeapLedgerPlugin.HeapClaim {
        @Override
        public long mib(Task task) {
            PitestTask pitest = (PitestTask) task;
            long main = HeapBudget.parseMiB(pitest.getMaxHeapSize() != null ? pitest.getMaxHeapSize() : execHeap);
            long minion = Math.addExact(HeapBudget.parseMiB(testHeap), Math.max(Math.multiplyExact(2L, HeapBudget.parseMiB(childHeap)), childrenFloorMiB));
            return Math.addExact(main, Math.multiplyExact((long) Math.max(1, pitest.getThreads().getOrElse(1)), minion));
        }
    }

    private static void configure(Project project, PitestPluginExtension pitest, MutationTestingExtension extension) {
        ProviderFactory providers = project.getProviders();
        pitest.getPitestVersion().set(extension.getPitestVersion());
        pitest.getJunit5PluginVersion().set(extension.getJunit5PluginVersion());
        pitest.getThreads().set(extension.getThreads());
        SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
        pitest.getTestSourceSets().set(extension.getTestSourceSets().map(names -> names.stream().map(sourceSets::getByName).toList()));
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
    private static List<String> minionArguments(Project project, MutationTestingExtension extension) {
        Map<String, String> ownFolders = TestIsolation.systemProperties(project, PitestPlugin.PITEST_TASK_NAME);
        Set<String> arguments = new LinkedHashSet<>();
        arguments.add("-Xmx" + HeapSizes.of(project.getProviders()).test().get());
        arguments.addAll(UTF_8_OUTPUT);
        List<String> sourceSets = extension.getTestSourceSets().get();
        for (Test test : project.getTasks().withType(Test.class).named(name -> TestSuites.TEST.equals(name) || TestSuites.DATABASE_TEST.equals(name) || sourceSets.contains(name))) {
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
