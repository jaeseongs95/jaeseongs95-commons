// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskCollection;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.testing.Test;
import org.gradle.process.JavaForkOptions;

/**
 * The extension {@code testSuites} of a module: what its script says of the suites of its tests, which are the task {@code test} and, on a module of database tests,
 * {@code databaseTest}, with the parts either may be run in.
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

    /**
     * Creates the extension for a project's test suites; instantiated by Gradle.
     *
     * @param project the Gradle project to which this extension belongs
     */
    @Inject
    public TestSuites(Project project) {
        this.project = project;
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
     * Whether the temporary folder of the suites must be private to its owner. False unless stated.
     *
     * @return property controlling whether each suite uses a private temporary folder
     */
    public abstract Property<Boolean> getPrivateTemporaryFolder();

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

    /**
     * The suite a task runs: its own name, or for a part of a suite ({@code testPart2}) the suite's.
     *
     * @param taskName the Gradle test task name
     * @return the base suite name without any trailing {@code Part<n>} suffix
     */
    public static String suiteOf(String taskName) {
        return PART.matcher(taskName).replaceFirst("");
    }

    /**
     * The Test tasks that run a suite of this module or a part of one.
     *
     * @return collection of suite and suite-part test tasks
     */
    public TaskCollection<Test> tasks() {
        return project.getTasks().withType(Test.class).named(name -> isSuite(suiteOf(name)));
    }

    /**
     * The Test tasks that run one suite or a part of it.
     *
     * @param suite the base suite name
     * @return collection of test tasks belonging to {@code suite}
     */
    public TaskCollection<Test> tasks(String suite) {
        return project.getTasks().withType(Test.class).named(name -> suite.equals(suiteOf(name)));
    }

    static boolean isSuite(String name) {
        return TEST.equals(name) || DATABASE_TEST.equals(name);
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
        if (!settings.property("test.parts").map(Boolean::parseBoolean).getOrElse(false)) {
            return;
        }
        Part part = project.getObjects().newInstance(Part.class);
        classes.execute(part);
        String suite = suiteOf(name);
        var registered = register(name, test -> {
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

    /**
     * Registers a Test task on the classes of the source set {@code test}. The class path is asked of the source set when it is used, not now: java-test-fixtures replaces the source set's
     * {@code runtimeClasspath} when it is applied (gradle/gradle#10872), and the collection read before that would hold the main output folders next to the module's main jar, so every
     * class path resource of the module (the migration scripts) was found twice.
     */
    TaskProvider<Test> register(String name, Action<? super Test> action) {
        SourceSet tests = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.TEST_SOURCE_SET_NAME);
        return project.getTasks().register(name, Test.class, test -> {
            test.setGroup("verification");
            test.setTestClassesDirs(tests.getOutput().getClassesDirs());
            test.setClasspath(project.files((Callable<FileCollection>) tests::getRuntimeClasspath));
            action.execute(test);
        });
    }
}
