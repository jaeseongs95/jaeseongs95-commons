// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules over source text themselves: a rule that finds nothing in a bad source lets every module pass. */
@VeridgerKind("UNIT")
class SourceRulesTest {

    // TODO-CASE The operating system rule finds the OS name, an OS-named helper and a sniffed path separator, and not a split of the PATH.
    @Test
    void negativeControl_theOperatingSystemRuleDetectsTheOsName(@TempDir Path dir) throws IOException {
        // the tokens are joined at run time so that this source file does not trip the rule it tests
        String key = String.join(".", "os", "name");
        Files.writeString(dir.resolve("BadOsName.java"), "class BadOsName { String s = System.getProperty(\"" + key + "\"); }");
        String helper = "is" + "Windows";
        Files.writeString(dir.resolve("BadHelper.java"), "class BadHelper { boolean x = " + helper + "(); }");
        String sep = "path" + "Separator";
        Files.writeString(dir.resolve("BadPathSep.java"),
                "class BadPathSep { boolean x = \";\".equals(java.io.File." + sep + "); }");
        Files.writeString(dir.resolve("GoodPathSep.java"),
                "class GoodPathSep { String x = String.join(java.io.File." + sep + ", \"a\", \"b\"); }");

        List<String> detected = SourceRules.operatingSystemDetection(dir);
        assertThat(detected).hasSize(3);
        assertThat(detected).anyMatch(p -> p.contains("BadOsName.java"))
                .anyMatch(p -> p.contains("BadHelper.java"))
                .anyMatch(p -> p.contains("BadPathSep.java"))
                .noneMatch(p -> p.contains("GoodPathSep.java"));
    }

    // TODO-CASE The operating system rule reads build scripts, also one named by itself.
    @Test
    @DisplayName("a build script that decides by the path separator or asks Gradle for the operating system is found, also when "
            + "the script is named by itself; one that splits the PATH by the separator is not")
    void theOperatingSystemRuleReadsBuildScripts(@TempDir Path dir) throws IOException {
        // joined at run time so that this source file does not trip the rule it tests
        String sep = "File.path" + "Separator";
        Path sniffing = Files.writeString(dir.resolve("build.gradle.kts"),
                "val npm = if (" + sep + " == \";\") \"npm.cmd\" else \"npm\"\n");
        Path asking = Files.writeString(dir.resolve("asking.gradle.kts"),
                "val os = " + "Operating" + "System.current()\n");
        Files.writeString(dir.resolve("probing.gradle.kts"), "val folders = System.getenv(\"PATH\").split(" + sep + ")\n");

        assertThat(SourceRules.operatingSystemDetection(dir)).hasSize(2)
                .anyMatch(p -> p.startsWith(sniffing + ":1: ")).anyMatch(p -> p.startsWith(asking + ":1: "));
        assertThat(SourceRules.operatingSystemDetection(sniffing)).hasSize(1);
    }

    // TODO-CASE Injection annotations are found however they are written, and the words in text or comments are not.
    @Test
    @DisplayName("an annotation that injects a part is found behind another annotation, a comment or a literal, and by its full name; the words in a text or a comment are not")
    void theInjectionRuleReadsTheCodeAlone(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("Injected.java"), """
                class Injected {
                    @Qualifier("primary") @Autowired Foo first;
                    /* ctor */ @Autowired(required = false) Foo second;
                    @Value("x") @jakarta.inject.Inject Foo third;
                    void set(@Lazy @ Autowired Foo fourth) { }
                }
                """);
        Files.writeString(dir.resolve("Clean.java"), """
                /** Not {@code @Autowired}: @Inject */
                class Clean {
                    // @Autowired
                    @AutowiredLike String text = "@Autowired";
                }
                """);

        assertThat(SourceRules.injectionAnnotations(dir)).extracting(place -> place.substring(place.indexOf(".java:")))
                .containsExactly(".java:2: @Autowired", ".java:3: @Autowired", ".java:4: @jakarta.inject.Inject", ".java:5: @Autowired");
    }

    // TODO-CASE A detection is reported with its file and line.
    @Test
    void aDetectionIsReportedWithItsLine(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("Reads.java"),
                "class Reads {\n\n    String s = \"" + String.join(".", "os", "arch") + "\";\n}\n");

        assertThat(SourceRules.operatingSystemDetection(dir)).singleElement().asString().startsWith(file + ":3: ");
    }

    // TODO-CASE A forbidden switch in a build file is found with its line and a clean file passes.
    @Test
    void aBuildFileWithASwitchIsFoundAndOneWithoutIsNot(@TempDir Path dir) throws IOException {
        Path opening = Files.writeString(dir.resolve("build.gradle.kts"), "plugins { }\n// jvmArgs(\"--add-opens\")\n");
        Path plain = Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"x\"\n");
        List<String> switches = List.of("--add-opens", "--enable-preview");

        assertThat(SourceRules.forbiddenBuildSwitches(List.of(opening, plain), switches))
                .containsExactly(opening + ":2: contains --add-opens");
        assertThat(SourceRules.forbiddenBuildSwitches(List.of(plain), switches)).isEmpty();
    }

    // TODO-CASE The Java files of a folder are listed in the order of their paths.
    @Test
    void theJavaFilesOfAFolderAreListed(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(Files.createDirectories(dir.resolve("b")).resolve("B.java"), "class B { }");
        Path other = Files.writeString(dir.resolve("A.java"), "class A { }");
        Files.writeString(dir.resolve("notes.txt"), "x");

        assertThat(SourceRules.javaFiles(dir)).containsExactly(other, file);
    }

    // TODO-CASE A source rule with no file or a missing root fails instead of passing.
    @Test
    void aRuleWithoutAFileToReadFails(@TempDir Path dir) {
        assertThatThrownBy(() -> SourceRules.operatingSystemDetection(dir)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.injectionAnnotations(dir)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.forbiddenBuildSwitches(List.of(), List.of("--add-opens")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.forbiddenBuildSwitches(List.of(dir.resolve("build.gradle.kts")), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.operatingSystemDetection(dir.resolve("missing")))
                .isInstanceOf(UncheckedIOException.class);
    }
}
