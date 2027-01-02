// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskCollection;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.testing.Test;
import org.gradle.process.JavaForkOptions;
import org.jspecify.annotations.Nullable;

/**
 * The extension {@code testSuites} of a module: the suites of its tests and what its script says of them. A suite is a task that runs tests: {@code test}, {@code databaseTest} on a module
 * of database tests, and each suite the script declares ({@link #suite}). A suite may be run in parts ({@link #part}), and the tests of one tag may be split off it ({@link #split}).
 * Isolation, the heap ledger, coverage, mutation testing and the settings of {@code test-conventions} and {@code database-tests} apply to every suite in the same way.
 */
public abstract class TestSuites {
    /** The name of the extension. */
    static final String NAME = "testSuites";
    /** The suite of the tests that need no database. */
    static final String TEST = "test";
    /** The suite of the tests that use a database. */
    static final String DATABASE_TEST = "databaseTest";
    private static final Pattern PART = Pattern.compile("Part[0-9]+$");

    private final Project project;
    /** The suites by name. */
    private final Map<String, Declared> suites = new LinkedHashMap<>();
    /** The tasks split off a suite, with the suite of each. */
    private final Map<String, String> splits = new HashMap<>();
    /** The splits that run alone. */
    private final Set<String> alone = new HashSet<>();
    /** The suites whose splits this run does not have. */
    private final Set<String> withoutSplits = new HashSet<>();
    private @Nullable FileCollection sharedTests;

    /**
     * Creates the extension for a project's test suites; instantiated by Gradle.
     *
     * @param project the Gradle project to which this extension belongs
     */
    @Inject
    public TestSuites(Project project) {
        this.project = project;
        suites.put(TEST, new Declared(SourceSet.TEST_SOURCE_SET_NAME, new SuiteSettings(project.getObjects().property(Integer.class))));
    }

    /** The extension of this project, which the first plugin that needs it makes; the Java plugin has been applied. */
    static TestSuites of(Project project) {
        TestSuites existing = project.getExtensions().findByType(TestSuites.class);
        if (existing != null) {
            return existing;
        }
        TestSuites suites = project.getExtensions().create(NAME, TestSuites.class, project);
        suites.getPrivateTemporaryFolder().convention(false);
        suites.tasks().configureEach(test -> test.getInputs().files(suites.getReads()).withPropertyName("suiteReads"));
        suites.offerSharedTests();
        suites.offerTestTasks();
        return suites;
    }

    /**
     * The files the tests of a suite read that a task of the build makes (jars, folders). They are an input of every task that runs these tests, a PIT run included, so each of them has them
     * made first.
     *
     * @return configurable file collection of build-produced files read by test suites
     */
    public abstract ConfigurableFileCollection getReads();

    /**
     * Whether the temporary folder and the isolated home of the suites must be private to their owner: a product may take a secret only from such a place, and may refuse a home that others can
     * change. False unless stated.
     *
     * @return property controlling whether each suite uses a private temporary folder and home
     */
    public abstract Property<Boolean> getPrivateTemporaryFolder();

    /** What a script says of one suite. */
    public interface Suite {
        /**
         * The test JVMs of the suite's task at the same time; {@code -P<prefix>.test.forks} goes before it, and it goes before the number of the database tests.
         *
         * @return property holding the number of forks
         */
        Property<Integer> getForks();

        /**
         * The suite computes: its one JVM runs a thread for each processor ({@link ConcurrentClasses#perProcessor}), and the tasks of such suites in the build run one at a time.
         */
        void fillsProcessors();
    }

    /** What a script says of a split. */
    public interface Split {
        /** The task runs alone: after every other test task of the build that the run holds, and one such task of the build at a time. For tests that hold a program to a real time limit. */
        void alone();
    }

    /** The classes a part of a suite takes, as patterns of test names. */
    public interface Part {
        /**
         * The classes the part takes; all of the suite's when it names none.
         *
         * @return list property of test-name include patterns
         */
        ListProperty<String> getInclude();

        /**
         * The classes it leaves out of those.
         *
         * @return list property of test-name exclude patterns
         */
        ListProperty<String> getExclude();
    }

    /** One suite: the source set whose classes it runs, and what the script says of it. */
    private record Declared(String sourceSet, SuiteSettings settings) {
    }

    private static final class SuiteSettings implements Suite {
        private final Property<Integer> forks;
        private boolean fills;

        private SuiteSettings(Property<Integer> forks) {
            this.forks = forks;
        }

        @Override
        public Property<Integer> getForks() {
            return forks;
        }

        @Override
        public void fillsProcessors() {
            fills = true;
        }
    }

    private static final class SplitSettings implements Split {
        private boolean alone;

        @Override
        public void alone() {
            alone = true;
        }
    }

    /** The processors of the machine, which the suites that fill them take one at a time. It holds nothing. */
    public abstract static class Processors implements BuildService<BuildServiceParameters.None> {
        /** Creates the build service; instantiated by Gradle. */
        public Processors() {
        }
    }

    /** The build as the place of the splits that run alone, one at a time. It holds nothing. */
    public abstract static class Alone implements BuildService<BuildServiceParameters.None> {
        /** Creates the build service; instantiated by Gradle. */
        public Alone() {
        }
    }

    /**
     * The suite a task runs: its own name, or for a part of a suite ({@code testPart2}) the suite's.
     *
     * @param taskName the Gradle test task name
     * @return the base suite name without any trailing {@code Part<n>} suffix
     */
    public static String suiteOf(String taskName) {
        return PART.matcher(taskName).replaceFirst("");
    }

    /** The suite a task belongs to: {@link #suiteOf}, and for a split the suite it is split off. */
    String owningSuite(String taskName) {
        String name = suiteOf(taskName);
        return splits.getOrDefault(name, name);
    }

    /** Whether a task runs a suite, a part of one or a split of one. */
    boolean runsSuite(String taskName) {
        return suites.containsKey(owningSuite(taskName));
    }

    /** Whether a name is that of a suite. */
    boolean isSuite(String name) {
        return suites.containsKey(name);
    }

    /**
     * The Test tasks that run a suite of this module, a part of one or a split of one.
     *
     * @return collection of suite, suite-part and split test tasks
     */
    public TaskCollection<Test> tasks() {
        return project.getTasks().withType(Test.class).named(this::runsSuite);
    }

    /**
     * The Test tasks that run one suite, a part of it or a split of it.
     *
     * @param suite the base suite name
     * @return collection of test tasks belonging to {@code suite}
     */
    public TaskCollection<Test> tasks(String suite) {
        return project.getTasks().withType(Test.class).named(name -> suite.equals(owningSuite(name)));
    }

    /** The Test tasks that run one suite or a part of it, its splits left out. */
    TaskCollection<Test> suiteAndParts(String suite) {
        return project.getTasks().withType(Test.class).named(name -> suite.equals(suiteOf(name)));
    }

    /**
     * Declares a suite, or names one there already is.
     *
     * @param name the suite's name
     * @return the source set whose classes the suite runs
     * @see #suite(String, Action)
     */
    public NamedDomainObjectProvider<SourceSet> suite(String name) {
        return suite(name, _ -> { });
    }

    /**
     * Declares a suite of tests, or says more of one there is ({@code test}, {@code databaseTest} or an earlier declaration). A new suite has the source set {@code src/<name>/java} and the task
     * {@code <name>}, which {@code check} runs. Its code sees the main classes and the dependencies of the main code, with JUnit Jupiter ({@code -P<prefix>.java.junit=false} leaves that out)
     * and what only the tests read when compiling.
     *
     * @param name the suite's name, which does not end in {@code Part} and a number
     * @param configure says what the suite needs
     * @return the source set whose classes the suite runs
     * @throws GradleException if the name is that of a part or of a split
     */
    public NamedDomainObjectProvider<SourceSet> suite(String name, Action<? super Suite> configure) {
        if (!suiteOf(name).equals(name) || splits.containsKey(name)) {
            throw new GradleException("testSuites.suite: " + name + " is the name of a part or of a split, not of a suite");
        }
        Declared declared = suites.get(name);
        if (declared == null) {
            declared = declare(name);
        }
        SuiteSettings settings = declared.settings();
        configure.execute(settings);
        suiteAndParts(name).configureEach(test -> {
            forks(test, null);
            if (settings.fills) {
                ConcurrentClasses.perProcessor(test);
                test.usesService(project.getGradle().getSharedServices().registerIfAbsent("testProcessors", Processors.class, spec -> spec.getMaxParallelUsages().set(1)));
            }
        });
        return sourceSets().named(declared.sourceSet());
    }

    /**
     * Splits the tests of one JUnit tag off a suite into a task of their own. The suite, and every suite that runs the same classes, leaves them out. The task runs them with the classes and
     * the class path of the suite; one split off a suite that runs on the database has that database and its lane, and is not there in a run that names another product. {@code check} runs the
     * task when it runs the suite.
     *
     * @param suite the suite the tests belong to
     * @param task the name of the new task
     * @param tag the JUnit tag of its tests
     * @param configure says how the task runs
     * @throws GradleException if there is no such suite
     */
    public void split(String suite, String task, String tag, Action<? super Split> configure) {
        Declared declared = requireSuite("testSuites.split", suite);
        if (suites.containsKey(task) || splits.containsKey(task) || !suiteOf(task).equals(task)) {
            throw new GradleException("testSuites.split: the task " + task + " needs a name that no suite, part or split has");
        }
        SplitSettings settings = new SplitSettings();
        configure.execute(settings);
        project.getTasks().withType(Test.class).named(name -> {
            Declared other = suites.get(suiteOf(name));
            return other != null && other.sourceSet().equals(declared.sourceSet());
        }).configureEach(test -> test.useJUnitPlatform(platform -> platform.excludeTags(tag)));
        if (withoutSplits.contains(suite)) {
            return;
        }
        splits.put(task, suite);
        FileCollection others = null;
        if (settings.alone) {
            alone.add(task);
            others = sharedTests();
        }
        FileCollection after = others;
        TaskProvider<Test> registered = register(task, declared.sourceSet(), test -> {
            test.setDescription("Runs the tests tagged " + tag + " of the suite " + suite + (settings.alone ? ", alone." : "."));
            test.useJUnitPlatform(platform -> platform.includeTags(tag));
            test.shouldRunAfter(project.getTasks().named(TEST));
            if (after != null) {
                test.usesService(project.getGradle().getSharedServices().registerIfAbsent("aloneTests", Alone.class, spec -> spec.getMaxParallelUsages().set(1)));
                test.mustRunAfter(after);
            }
        });
        if (!DATABASE_TEST.equals(suite)) {
            project.getTasks().named("check", check -> check.dependsOn(registered));
        }
    }

    /** Leaves out of this run the splits of a suite, those declared already included: their tests are of the default database and the run names another one. */
    void withoutSplits(String suite) {
        withoutSplits.add(suite);
        project.getTasks().withType(Test.class).named(name -> suite.equals(splits.get(name)))
                .configureEach(test -> test.onlyIf("its tests are those of the default database", _ -> false));
    }

    /**
     * Sets the test JVMs of a task at the same time: {@code -P<prefix>.test.forks}, else what its suite states, else {@code otherwise}; with none of them the task keeps what it has. Each
     * plugin that has a say calls this, so the order in which they configure a task does not matter.
     */
    void forks(Test test, @Nullable Integer otherwise) {
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        if (settings.property("test.forks").isPresent()) {
            test.setMaxParallelForks(settings.positiveInt("test.forks", 1));
            return;
        }
        Declared declared = suites.get(suiteOf(test.getName()));
        Integer forks = declared != null && declared.settings().forks.isPresent() ? declared.settings().forks.get() : otherwise;
        if (forks != null) {
            test.setMaxParallelForks(forks);
        }
    }

    /**
     * A part of a suite ({@code -P<prefix>.test.parts=true}, for a run of whole suites): the parts of a long suite run at the same time, each in its own JVM with its own isolated folders. The suite's
     * task then runs no test and depends on its parts, so {@code test} still runs every test of the module. The parts of a suite are made so that together they take each class once. Without
     * the property no part exists: {@code --tests} filters only the task it follows, so a run that picks tests leaves the property out. The result folders of a part are its
     * suite's (a reader of the results reads a part name as its suite).
     *
     * @param name the suite's name followed by {@code Part} and a number
     * @param classes configures the include and exclude test-name patterns for this part
     */
    public void part(String name, Action<? super Part> classes) {
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        if (!settings.flag("test.parts", false)) {
            return;
        }
        Part part = project.getObjects().newInstance(Part.class);
        classes.execute(part);
        String suite = suiteOf(name);
        var registered = register(name, requireSuite("testSuites.part", suite).sourceSet(), test -> {
            test.setDescription("Runs a part of " + suite + " at the same time as its other parts (-P" + settings.name("test.parts") + "=true).");
            part.getInclude().get().forEach(test.getFilter()::includeTestsMatching);
            part.getExclude().get().forEach(test.getFilter()::excludeTestsMatching);
        });
        project.getTasks().named(suite, Test.class, test -> {
            test.dependsOn(registered);
            // Its parts run its tests (-P<prefix>.test.parts=true).
            test.onlyIf(_ -> false);
        });
    }

    /**
     * Isolates the JVM of a task that is no Test task but runs test classes, as the tests' JVMs are.
     *
     * @param <T> the task type implementing {@link JavaForkOptions}
     * @param task the task whose forked JVM environment and directories are isolated
     */
    public <T extends Task & JavaForkOptions> void isolate(T task) {
        TestIsolation.isolate(project, task, project.getProviders().provider(() -> false));
    }

    /** Declares a suite that runs the classes of the source set {@code test} and registers its task; {@code check} does not run it. */
    void declareOnTestClasses(String name, Action<? super Test> action) {
        suites.put(name, new Declared(SourceSet.TEST_SOURCE_SET_NAME, new SuiteSettings(project.getObjects().property(Integer.class))));
        register(name, SourceSet.TEST_SOURCE_SET_NAME, action);
    }

    private Declared requireSuite(String caller, String suite) {
        Declared declared = suites.get(suite);
        if (declared == null) {
            throw new GradleException(caller + ": there is no suite " + suite + " (the suites are " + List.copyOf(suites.keySet()) + ")");
        }
        return declared;
    }

    private SourceSetContainer sourceSets() {
        return project.getExtensions().getByType(SourceSetContainer.class);
    }

    /**
     * A new suite: a source set of its own that sees the main classes. Plain source sets, not JVM Test Suites, which add a JUnit of Gradle's own choosing next to the version the build's
     * platforms state.
     */
    private Declared declare(String name) {
        SourceSetContainer sourceSets = sourceSets();
        SourceSet main = sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        SourceSet test = sourceSets.getByName(SourceSet.TEST_SOURCE_SET_NAME);
        ConfigurationContainer configurations = project.getConfigurations();
        // The main classes and resources come before the libraries, as in the built-in suite, so a library that holds a resource of the same name does not hide the program's own.
        SourceSet suite = sourceSets.create(name, sourceSet -> {
            sourceSet.setCompileClasspath(main.getOutput().plus(configurations.getByName(sourceSet.getCompileClasspathConfigurationName())));
            sourceSet.setRuntimeClasspath(sourceSet.getOutput().plus(main.getOutput()).plus(configurations.getByName(sourceSet.getRuntimeClasspathConfigurationName())));
        });
        configurations.getByName(suite.getImplementationConfigurationName()).extendsFrom(configurations.getByName(main.getImplementationConfigurationName()));
        configurations.getByName(suite.getRuntimeOnlyConfigurationName()).extendsFrom(configurations.getByName(main.getRuntimeOnlyConfigurationName()));
        // What the tests only read when compiling (nullness annotations, Lombok) is the same for every suite.
        configurations.getByName(suite.getCompileOnlyConfigurationName()).extendsFrom(configurations.getByName(test.getCompileOnlyConfigurationName()));
        configurations.getByName(suite.getAnnotationProcessorConfigurationName()).extendsFrom(configurations.getByName(test.getAnnotationProcessorConfigurationName()));
        if (new ConsumerSettings(project.getProviders()).flag("java.junit", true)) {
            DependencyHandler dependencies = project.getDependencies();
            dependencies.add(suite.getImplementationConfigurationName(), "org.junit.jupiter:junit-jupiter");
            dependencies.add(suite.getRuntimeOnlyConfigurationName(), "org.junit.platform:junit-platform-launcher");
        }
        Declared declared = new Declared(name, new SuiteSettings(project.getObjects().property(Integer.class)));
        suites.put(name, declared);
        TaskProvider<Test> registered = register(name, name, task -> {
            task.setDescription("Runs the tests of src/" + name + ".");
            task.useJUnitPlatform();
            task.shouldRunAfter(project.getTasks().named(TEST));
        });
        project.getTasks().named("check", check -> check.dependsOn(registered));
        return declared;
    }

    /**
     * Registers a Test task on the classes of a source set. The class path is asked of the source set when it is used, not now: java-test-fixtures replaces the source set's
     * {@code runtimeClasspath} when it is applied (gradle/gradle#10872), and the collection read before that would hold the main output folders next to the module's main jar, so every
     * class path resource of the module (the migration scripts) was found twice.
     */
    TaskProvider<Test> register(String name, String sourceSet, Action<? super Test> action) {
        SourceSet tests = sourceSets().getByName(sourceSet);
        return project.getTasks().register(name, Test.class, test -> {
            test.setGroup("verification");
            test.setTestClassesDirs(tests.getOutput().getClassesDirs());
            test.setClasspath(project.files((Callable<FileCollection>) tests::getRuntimeClasspath));
            action.execute(test);
        });
    }

    /** What the splits of the other modules that run alone come after: the test tasks of this module that run beside others. The file is never written; it only carries the tasks. */
    private void offerSharedTests() {
        TaskCollection<Test> shared = project.getTasks().withType(Test.class).matching(test -> !alone.contains(test.getName()));
        ModuleOutputs.offer(project, "sharedTestsElements", ModuleOutputs.SHARED_TESTS, offered -> offered.getOutgoing()
                .artifact(project.getLayout().getBuildDirectory().file("shared-tests"), artifact -> artifact.builtBy(shared)));
    }

    /** The test tasks of this module, for what must run after them ({@link ModuleOutputs#TEST_TASKS}). The file is never written; it only carries the tasks. */
    private void offerTestTasks() {
        ModuleOutputs.offer(project, "testTasksElements", ModuleOutputs.TEST_TASKS, offered -> offered.getOutgoing()
                .artifact(project.getLayout().getBuildDirectory().file("test-tasks"), artifact -> artifact.builtBy(tasks())));
    }

    /** The test tasks of every module of the build that run beside others, for {@code mustRunAfter}. Taken once, when a split is declared: no configuration can be made while a task is configured. */
    private FileCollection sharedTests() {
        FileCollection taken = sharedTests;
        if (taken == null) {
            // Only the paths of the other projects are read, which isolated projects allow.
            List<String> modules = project.getRootProject().getAllprojects().stream().map(each -> each.getIsolated().getPath()).toList();
            var offered = ModuleOutputs.take(project, "allSharedTests", ModuleOutputs.SHARED_TESTS, modules);
            taken = offered.get().getIncoming().artifactView(view -> view.lenient(true)).getFiles();
            sharedTests = taken;
        }
        return taken;
    }
}
