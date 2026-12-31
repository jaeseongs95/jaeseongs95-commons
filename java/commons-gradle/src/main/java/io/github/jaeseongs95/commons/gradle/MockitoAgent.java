// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.util.stream.StreamSupport;

import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Mockito as an agent of the test JVM from its start, in a module that has Mockito on its test class path. Mockito otherwise attaches itself while the JVM runs, which the JDK warns of and will
 * refuse by default (JEP 451): <a href="https://javadoc.io/doc/org.mockito/mockito-core/latest/org.mockito/org/mockito/Mockito.html#0.3">Mockito documentation, section 0.3</a>
 */
public final class MockitoAgent implements CommandLineArgumentProvider {
    private static final String JAR = "mockito-core-";
    private static final String OPTION = "-javaagent:";

    private final FileCollection jar;

    private MockitoAgent(FileCollection jar) {
        this.jar = jar;
    }

    static MockitoAgent on(FileCollection classPath) {
        return new MockitoAgent(classPath.filter(file -> file.getName().startsWith(JAR)));
    }

    /** Whether an argument of a JVM is the one this provider gives. */
    static boolean isArgument(String argument) {
        return argument.startsWith(OPTION) && new File(argument.substring(OPTION.length())).getName().startsWith(JAR);
    }

    /**
     * The jar of mockito-core, or nothing for a module without Mockito.
     *
     * @return file collection containing the {@code mockito-core} JAR if present
     */
    @Classpath
    public FileCollection getJar() {
        return jar;
    }

    @Override
    public Iterable<String> asArguments() {
        return StreamSupport.stream(jar.spliterator(), false).map(file -> OPTION + file.getAbsolutePath()).toList();
    }
}
