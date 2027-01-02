// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/** Prints and writes the times of the last test run of every module: per module and suite, and the slowest test classes. */
@UntrackedTask(because = "it reads the results that the last test run left, whichever build ran it")
public abstract class TestTimeSummaryTask extends DefaultTask {
    /** Creates the task; instantiated by Gradle. */
    public TestTimeSummaryTask() {
    }

    /**
     * The modules read: the name in the summary to the absolute project folder, whose {@code build/test-results} holds the results.
     *
     * @return property holding the modules
     */
    @Internal
    public abstract MapProperty<String, String> getModules();

    /**
     * How many of the slowest classes are named.
     *
     * @return property holding the number
     */
    @Input
    public abstract Property<Integer> getSlowest();

    /**
     * The file the summary is written to, besides the output of the build.
     *
     * @return property holding the file
     */
    @OutputFile
    public abstract RegularFileProperty getReport();

    @TaskAction
    void summarise() {
        Map<String, Path> modules = getModules().get().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> Path.of(entry.getValue())));
        String text = TestTimes.render(TestTimes.read(modules), getSlowest().get());
        Path report = getReport().get().getAsFile().toPath();
        try {
            Files.createDirectories(report.getParent());
            Files.writeString(report, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        getLogger().lifecycle(text);
    }
}
