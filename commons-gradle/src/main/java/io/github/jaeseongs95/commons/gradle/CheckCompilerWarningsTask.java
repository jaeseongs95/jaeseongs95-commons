// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskCollection;
import org.gradle.api.tasks.compile.JavaCompile;

/**
 * Fails when a compile task of a module does not have every warning of the compiler on and as an error. It reads the options the tasks run with, not the text of a build script, so every
 * spelling that turns a category off is seen: {@code -Xlint} takes a list of keys, any of which may be put off with a minus, and {@code none} puts all of them off
 * (<a href="https://docs.oracle.com/en/java/javase/25/docs/specs/man/javac.html">javac</a>).
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class CheckCompilerWarningsTask extends DefaultTask {
    /** The one category that is off: javac warns there of every annotation that no processor claims, and Lombok, the only processor, claims only its own. */
    private static final String ALLOWED = "-processing";
    private static final String LINT = "-Xlint";
    private static final String WARNINGS_OFF = "options.isWarnings = false";
    private static final String FAIL_ON_ERROR_OFF = "options.isFailOnError = false";

    /** Creates the task; instantiated by Gradle. */
    public CheckCompilerWarningsTask() {
    }

    /**
     * The compiler arguments of each compile task, by its path.
     *
     * @return map property from compile task path to its effective compiler arguments
     */
    @Input
    public abstract MapProperty<String, List<String>> getCompilerArguments();

    /** Reads the options of the tasks when this task is about to run. */
    void read(TaskCollection<JavaCompile> tasks) {
        getCompilerArguments().set(getProject().getProviders().provider(() -> {
            Map<String, List<String>> arguments = new TreeMap<>();
            for (JavaCompile task : tasks) {
                List<String> stated = new ArrayList<>(task.getOptions().getAllCompilerArgs());
                if (!task.getOptions().isWarnings()) {
                    stated.add(WARNINGS_OFF);
                }
                if (!task.getOptions().isFailOnError()) {
                    stated.add(FAIL_ON_ERROR_OFF);
                }
                arguments.put(task.getPath(), stated);
            }
            return arguments;
        }));
    }

    /** Verifies that no compile task disables compiler warnings or error reporting, failing the build otherwise. */
    @TaskAction
    public void check() {
        List<String> problems = new ArrayList<>();
        getCompilerArguments().get().forEach((task, arguments) -> problems(arguments).forEach(problem -> problems.add(task + ": " + problem)));
        if (!problems.isEmpty()) {
            throw new GradleException("A warning of the compiler is turned off; the code is changed instead:\n - " + String.join("\n - ", problems));
        }
    }

    /** What is wrong with the arguments of one compile task. */
    static List<String> problems(List<String> arguments) {
        List<String> problems = new ArrayList<>();
        boolean all = false;
        for (String argument : arguments) {
            if (argument.equals(LINT)) {
                all = true;
            } else if (argument.startsWith(LINT + ":")) {
                for (String key : argument.substring(LINT.length() + 1).split(",")) {
                    all |= key.equals("all");
                    if (key.equals("none") || key.startsWith("-") && !key.equals(ALLOWED)) {
                        problems.add(argument + " turns off " + key);
                    }
                }
            } else if (argument.equals("-nowarn") || argument.equals(WARNINGS_OFF)) {
                problems.add(argument + " turns off the warnings");
            } else if (argument.equals(FAIL_ON_ERROR_OFF)) {
                problems.add(argument + " ignores compiler errors");
            } else if (argument.startsWith("@")) {
                problems.add(argument + " passes an uninspected javac argument file");
            }
        }
        if (!all) {
            problems.add("-Xlint:all is missing");
        }
        if (!arguments.contains("-Werror")) {
            problems.add("-Werror is missing");
        }
        return problems;
    }
}
