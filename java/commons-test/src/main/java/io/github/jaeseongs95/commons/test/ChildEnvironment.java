// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.util.List;
import java.util.Map;

/**
 * Sets and removes variables in the environment of a child process that a test starts, without regard to the case of the names. Windows treats the names of variables without case,
 * but the map of {@link ProcessBuilder#environment()} keeps every name as it is written, and the shell that started the tests decides the case of the names it hands down. A plain
 * {@code put} with a name in another case adds a second variable next to the inherited one, and a plain {@code remove} leaves the one in another case in place. The methods here
 * first remove every name that equals the given one without case.
 */
public final class ChildEnvironment {
    /**
     * The variables through which the environment hands options or a class path to every JVM that starts: a test that starts a JVM of its own removes them, so the JVM runs with the
     * options of the test only.
     */
    public static final List<String> JVM_OPTION_VARIABLES = List.of("CLASSPATH", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    private ChildEnvironment() {
    }

    /**
     * Sets {@code name} to {@code value} and leaves no other name that differs from it in case only; other variables are kept.
     *
     * @param environment the map of {@link ProcessBuilder#environment()}
     * @param name variable name
     * @param value variable value
     */
    public static void put(Map<String, String> environment, String name, String value) {
        environment.keySet().removeIf(name::equalsIgnoreCase);
        environment.put(name, value);
    }

    /**
     * {@link #put(Map, String, String)} for each variable of {@code variables}.
     *
     * @param environment the map of {@link ProcessBuilder#environment()}
     * @param variables names and values to set
     */
    public static void putAll(Map<String, String> environment, Map<String, String> variables) {
        variables.forEach((name, value) -> put(environment, name, value));
    }

    /**
     * Removes every variable whose name equals one of {@code names} without case; other variables are kept.
     *
     * @param environment the map of {@link ProcessBuilder#environment()}
     * @param names variable names to remove
     */
    public static void remove(Map<String, String> environment, List<String> names) {
        environment.keySet().removeIf(present -> names.stream().anyMatch(present::equalsIgnoreCase));
    }

    /**
     * {@link #remove(Map, List)} for the names given one by one.
     *
     * @param environment the map of {@link ProcessBuilder#environment()}
     * @param names variable names to remove
     */
    public static void remove(Map<String, String> environment, String... names) {
        remove(environment, List.of(names));
    }
}
