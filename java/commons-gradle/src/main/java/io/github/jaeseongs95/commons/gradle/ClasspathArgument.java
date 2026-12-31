// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import java.util.Objects;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * A class path handed to the JVM of a task as a system property: {@code -D<property>=<files joined by the path separator>}. The files are resolved when the JVM starts, not when the build is
 * configured, and they are an input of the task that has this provider in its {@code jvmArgumentProviders}, with the tasks that make them:
 * <a href="https://docs.gradle.org/current/userguide/incremental_build.html">Gradle, incremental build</a>.
 *
 * @param property the name of the system property to pass
 * @param files the files that make up the class path
 */
public record ClasspathArgument(String property, FileCollection files) implements CommandLineArgumentProvider {
    /** Validates that {@code property} and {@code files} are non-null. */
    public ClasspathArgument {
        Objects.requireNonNull(property, "property");
        Objects.requireNonNull(files, "files");
    }

    /**
     * Returns the name of the system property.
     *
     * @return the system property name
     */
    @Input
    public String getProperty() {
        return property;
    }

    /**
     * Returns the files of the class path.
     *
     * @return the class path file collection
     */
    @Classpath
    public FileCollection getFiles() {
        return files;
    }

    /** Returns the single {@code -D<property>=<classpath>} JVM argument. */
    @Override
    public Iterable<String> asArguments() {
        return List.of("-D" + property + "=" + files.getAsPath());
    }
}
