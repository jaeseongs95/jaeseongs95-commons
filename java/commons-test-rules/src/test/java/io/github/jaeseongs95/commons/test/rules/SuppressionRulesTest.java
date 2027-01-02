// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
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

    // TODO-CASE every inline marker is found however it is spaced, and in a document everywhere but in a code span
    @Test
    void everyMarkerIsFound(@TempDir Path root) throws IOException {
        // a ~ keeps this source from holding the markers that it plants
        List<String> markers = Stream.of("NO~SONAR", "no~inspection", "@Suppress~FBWarnings", "CHECKSTYLE~:OFF", "spotless~:off",
                "# no~qa", "# no~sec", "# pylint: ~disable", "# type: ~ignore", "# pragma: no ~cover", "# pyright: ~ignore",
                "eslint~-disable", "istanbul ~ignore", "c8 ~ignore", "v8 ~ignore", "@ts-~ignore", "@ts-~expect-error",
                "@ts-~nocheck", "node:~coverage", "// no~lint", "#[al~low", "#![al~low", "NO~LINT", "shellcheck ~disable",
                "hadolint ~ignore", "hadolint global ~ignore", "check=~skip", "#pragma warning ~disable",
                "#pragma warning~(disable", "#pragma GCC diagnostic ~ignored", "#pragma clang diagnostic ~ignored",
                "Suppress~Message", "yamllint ~disable", "zizmor: ~ignore", "stylelint~-disable", "markdownlint~-disable")
                .map(marker -> marker.replace("~", "")).toList();
        List<String> expected = new ArrayList<>();
        for (int at = 0; at < markers.size(); at++) {
            Files.writeString(root.resolve("m" + at + ".txt"), markers.get(at) + "\n");
            expected.add("m" + at + ".txt:1: " + markers.get(at));
        }
        Files.writeString(root.resolve("spaced.txt"), "#no~qa\n#  type:~ignore\n//no~lint\n".replace("~", ""));
        expected.addAll(List.of("spaced.txt:1: # no" + "qa", "spaced.txt:2: # type: " + "ignore", "spaced.txt:3: // no" + "lint"));
        Files.writeString(root.resolve("span.md"), "Forbidden: `NO~SONAR`, `eslint~-disable` and `# no~qa`.\n".replace("~", ""));
        Files.writeString(root.resolve("tick.md"), "one ` tick\nint a; // NO~SONAR\nanother ` tick\n".replace("~", ""));
        Files.writeString(root.resolve("fence.md"), "```java\nint a; // NO~SONAR\n```\n".replace("~", ""));
        Files.writeString(root.resolve("a.js"), "`x` // `eslint~-disable`\n".replace("~", ""));
        Files.writeString(root.resolve("web.dockerfile"), "NO~SONAR\n".replace("~", ""));
        Files.writeString(root.resolve("Containerfile.dev"), "NO~SONAR\n".replace("~", ""));
        Files.writeString(root.resolve("LICENSE"), "NO~SONAR\n".replace("~", ""));
        expected.addAll(List.of("tick.md:2: NO" + "SONAR", "fence.md:2: NO" + "SONAR", "a.js:1: eslint" + "-disable",
                "web.dockerfile:1: NO" + "SONAR", "Containerfile.dev:1: NO" + "SONAR"));

        assertThat(SuppressionRules.problems(root, Set.of())).containsExactlyInAnyOrderElementsOf(expected);
    }

    // TODO-CASE qualified annotations and every restricted method are found, also after a text block that holds a quoted delimiter
    @Test
    void everyFormOfAnnotationAndRestrictedCallIsFound(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("C.java"), """
                /* S in a block comment */
                @edu.umd.cs.findbugs.annotations.SuppressFBWarnings
                class C {
                    String t = \"""
                            \\\""" // \""";
                    @S("x") int a;
                    void m() {
                        linker.upcallStub(handle, descriptor, arena);
                        System.load("a");
                        Runtime.getRuntime().loadLibrary("d");
                    }
                }
                """.replace("S(", SUPPRESS + "(").replace("S in", SUPPRESS + " in"));

        assertThat(SuppressionRules.problems(root, Set.of())).containsExactly(
                "C.java:2: @edu.umd.cs.findbugs.annotations.SuppressFBWarnings", "C.java:6: " + SUPPRESS,
                "C.java:8: .upcallStub(", "C.java:9: System.load(", "C.java:10: Runtime.getRuntime().loadLibrary(");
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
