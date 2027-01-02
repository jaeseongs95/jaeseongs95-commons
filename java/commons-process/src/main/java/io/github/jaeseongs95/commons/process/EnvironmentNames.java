// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * How this system treats letter case in the name of an environment variable, and the one way to look a variable up by name.
 *
 * <p>The rule is the system's own, so it is measured, not guessed from the system's name: {@link System#getenv(String)} answers for a name in the spelling the system
 * accepts, and a name that the system finds under another capitalization is a name that ignores case. The JDK's map of the environment ({@link System#getenv()} and
 * {@link ProcessBuilder#environment()}) is keyed by the spelling the environment was written with on every system, so a lookup that must follow the system's rule goes
 * through {@link #find}.
 */
public final class EnvironmentNames {
    /** Variables through which the loader of the system puts code of the caller's choice into any program, for {@link ToolProcess.Environment#removingPrefixes}. */
    public static final Set<String> CODE_INJECTION = Set.of("LD_PRELOAD", "LD_AUDIT", "DYLD_INSERT_LIBRARIES");
    /** {@link #CODE_INJECTION} and the variables through which options or classes get into a Java program. */
    public static final Set<String> JAVA_OPTIONS = Set.of("LD_PRELOAD", "LD_AUDIT", "DYLD_INSERT_LIBRARIES", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "CLASSPATH");
    private static final boolean HOST_IGNORES_CASE = ignoresCase(System.getenv(), System::getenv);

    private EnvironmentNames() {
    }

    /**
     * Whether this system finds a variable by its name whatever the letter case ({@code Path} is {@code PATH}), measured once on this process's own environment.
     *
     * @return {@code true} if the current host treats environment variable names case-insensitively
     */
    public static boolean hostIgnoresCase() {
        return HOST_IGNORES_CASE;
    }

    /**
     * Measures the rule of a system from its environment and its lookup by name: the first variable whose name has a letter and whose name with every letter's case swapped is
     * not another variable of the environment is asked for under the swapped spelling. A system that finds it ignores case. When no variable can tell (an empty environment, or
     * names with no letter), the answer is {@code false}, the rule that takes a name only as written.
     *
     * @param environment the environment as the JDK hands it over, keyed by the spelling it was written with
     * @param lookup the system's lookup of a variable by name ({@link System#getenv(String)})
     * @return {@code true} if {@code lookup} resolves a case-swapped variable name
     * @throws NullPointerException when {@code environment} or {@code lookup} is {@code null}
     */
    public static boolean ignoresCase(Map<? extends @Nullable String, ? extends @Nullable String> environment, Function<String, ? extends @Nullable String> lookup) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(lookup, "lookup");
        for (String name : environment.keySet().stream().filter(Objects::nonNull).sorted().toList()) {
            String swapped = swapCase(name);
            if (swapped.equals(name) || environment.containsKey(swapped)) {
                continue;
            }
            return lookup.apply(swapped) != null;
        }
        return false;
    }

    /**
     * The variable of a name in a JDK environment map, as the environment spells it: the exact spelling first. Where {@code ignoreCase} holds, any other spelling then, the
     * first by its characters when there are several.
     *
     * @param environment the environment map
     * @param name the variable name to search for
     * @param ignoreCase whether to fall back to case-insensitive matching
     * @return the matching entry, or empty if absent
     * @throws NullPointerException when {@code environment} or {@code name} is {@code null}
     */
    public static Optional<Map.Entry<String, String>> find(Map<? extends @Nullable String, ? extends @Nullable String> environment, String name, boolean ignoreCase) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(name, "name");
        String exact = environment.get(name);
        if (exact != null) {
            return Optional.of(Map.entry(name, exact));
        }
        if (!ignoreCase) {
            return Optional.empty();
        }
        return environment.entrySet().stream()
                .flatMap(variable -> {
                    String key = variable.getKey();
                    String value = variable.getValue();
                    return key != null && value != null && key.equalsIgnoreCase(name) ? Stream.of(Map.entry(key, value)) : Stream.empty();
                })
                .min(Map.Entry.comparingByKey());
    }

    /**
     * The value of a variable under this system's rule for names.
     *
     * @param environment the environment map
     * @param name the variable name to look up
     * @return the variable's value, or empty if absent
     * @throws NullPointerException when {@code environment} or {@code name} is {@code null}
     */
    public static Optional<String> value(Map<String, String> environment, String name) {
        return find(environment, name, HOST_IGNORES_CASE).map(Map.Entry::getValue);
    }

    private static String swapCase(String name) {
        StringBuilder swapped = new StringBuilder(name.length());
        name.codePoints().forEach(point -> {
            if (Character.isUpperCase(point)) {
                swapped.appendCodePoint(Character.toLowerCase(point));
            } else if (Character.isLowerCase(point)) {
                swapped.appendCodePoint(Character.toUpperCase(point));
            } else {
                swapped.appendCodePoint(point);
            }
        });
        return swapped.toString();
    }
}
