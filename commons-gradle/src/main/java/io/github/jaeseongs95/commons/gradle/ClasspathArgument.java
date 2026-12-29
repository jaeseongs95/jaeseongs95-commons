// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * A class path handed to the JVM of a task as a system property: {@code -D<property>=<files joined by the path separator>}. The files are resolved when the JVM starts, not when the build is
 * configured, and they are an input of the task that has this provider in its {@code jvmArgumentProviders}, with the tasks that make them:
 * <a href="https://docs.gradle.org/current/userguide/incremental_build.html">Gradle, incremental build</a>.
 */
public final class ClasspathArgument implements CommandLineArgumentProvider {
    private final String property;
    private final FileCollection files;

    public ClasspathArgument(String property, FileCollection files) {
        this.property = property;
        this.files = files;
    }

    /** The name of the system property. */
    @Input
    public String getProperty() {
        return property;
    }

    /** The files of the class path. */
    @Classpath
    public FileCollection getFiles() {
        return files;
    }

    @Override
    public Iterable<String> asArguments() {
        return List.of("-D" + property + "=" + files.getAsPath());
    }
}
