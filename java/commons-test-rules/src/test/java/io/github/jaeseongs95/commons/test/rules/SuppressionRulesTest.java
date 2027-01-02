// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule that nothing switches an analysis off. The markers are joined at run time, so this file holds none. */
@VeridgerKind("UNIT")
class SuppressionRulesTest {

    private static final String SUPPRESS = "@Suppress" + "Warnings";

    // TODO-CASE suppressing annotations and restricted calls are found in code and not in comments or literals
    @Test
    void annotationsAndRestrictedCallsAreFoundInCodeOnly(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("A.java"), """
                // S("a") in a comment
                S("restricted")
                class A {
                    String s = "S(b)";
                    String t = \"""
                            S("restricted")
                            \""";
                    @java.lang.Suppress
                    void m() {
                        SymbolLookup.libraryLookup("kernel32", arena);
                        linker.downcallHandle(a, b);
                        segment.reinterpret(8);
                        System.loadLibrary("b");
                        Runtime.getRuntime().load("c");
                    }
                }
                """.replace("S(", SUPPRESS + "("));
        Files.writeString(root.resolve("B.java"), "class B { @Override public String toString() { return \"\"; } }\n");

        assertThat(SuppressionRules.problems(root, Set.of())).containsExactly("A.java:2: " + SUPPRESS,
                "A.java:8: @java.lang.Suppress", "A.java:10: libraryLookup(", "A.java:11: .downcallHandle(",
                "A.java:12: .reinterpret(", "A.java:13: System.loadLibrary(", "A.java:14: Runtime.getRuntime().load(");
    }

    // TODO-CASE inline markers of every language, analysis settings and lint switches are found, and a code span of a document is not
    @Test
    void markersAndSwitchesAreFound(@TempDir Path root) throws IOException {
        List<String> markers = List.of("NO" + "SONAR", "eslint" + "-disable", "# no" + "qa", "# shellcheck " + "disable",
                "# hadolint " + "ignore", "// no" + "lint", "#[al" + "low", "@ts-" + "ignore", "#pragma warning " + "disable");
        for (int at = 0; at < markers.size(); at++) {
            Files.writeString(root.resolve("m" + at + ".sh"), "x\n" + markers.get(at) + "\n");
        }
        Files.writeString(root.resolve("Dockerfile"), "# check=" + "skip=all\n");
        Files.createDirectories(root.resolve(".githooks"));
        Files.writeString(root.resolve(".githooks/commit-msg"), "#  type:" + "ignore\n");
        Files.writeString(root.resolve("sonar.properties"), "sonar." + "exclusions=**\n");
        Files.writeString(root.resolve("build.gradle.kts"), "options.compilerArgs.add(\"-Xlint:" + "none\")\n");
        Files.writeString(root.resolve("notes.md"), """
                Forbidden: `NO%1$s` and sonar.%2$s.
                `a` NO%1$s
                """.formatted("SONAR", "skip"));
        Files.writeString(root.resolve("image.png"), "NO" + "SONAR");
        Files.createDirectories(root.resolve("build"));
        Files.writeString(root.resolve("build/out.java"), "// NO" + "SONAR\n");

        List<String> problems = SuppressionRules.problems(root, Set.of());

        assertThat(problems).hasSize(markers.size() + 5)
                .contains(".githooks/commit-msg:1: # type: ignore", "Dockerfile:1: check=skip",
                        "build.gradle.kts:1: -Xlint:none", "notes.md:2: NO" + "SONAR",
                        "sonar.properties:1: sonar." + "exclusions")
                .noneMatch(problem -> problem.startsWith("image.png") || problem.startsWith("build/")
                        || problem.startsWith("notes.md:1"));
        assertThat(SuppressionRules.problems(root, Set.of("notes.md"))).hasSize(problems.size() - 1);
    }

    // TODO-CASE a clean repository passes, an empty one and a missing excluded file fail
    @Test
    void anEmptyRootAndAMissingExclusionFail(@TempDir Path root) throws IOException {
        assertThatThrownBy(() -> SuppressionRules.problems(root, Set.of())).isInstanceOf(IllegalArgumentException.class);
        Files.writeString(root.resolve("A.java"), "class A { }\n");

        assertThat(SuppressionRules.problems(root, Set.of())).isEmpty();
        assertThatThrownBy(() -> SuppressionRules.problems(root, Set.of("no.java")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
