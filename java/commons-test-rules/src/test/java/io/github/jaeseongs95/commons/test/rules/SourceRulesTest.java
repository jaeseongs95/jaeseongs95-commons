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
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules over source text themselves: a rule that finds nothing in a bad source lets every module pass. */
@VeridgerKind("UNIT")
class SourceRulesTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0190")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0191")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0192")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0193")
    void aDetectionIsReportedWithItsLine(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("Reads.java"),
                "class Reads {\n\n    String s = \"" + String.join(".", "os", "arch") + "\";\n}\n");

        assertThat(SourceRules.operatingSystemDetection(dir)).singleElement().asString().startsWith(file + ":3: ");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0194")
    void aBuildFileWithASwitchIsFoundAndOneWithoutIsNot(@TempDir Path dir) throws IOException {
        Path opening = Files.writeString(dir.resolve("build.gradle.kts"), "plugins { }\n// jvmArgs(\"--add-opens\")\n");
        Path plain = Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"x\"\n");
        Pattern switches = Pattern.compile("--add-opens|--enable-preview");

        assertThat(SourceRules.forbiddenText(List.of(opening, plain), switches))
                .containsExactly(opening + ":2: contains --add-opens");
        assertThat(SourceRules.forbiddenText(List.of(plain), switches)).isEmpty();
    }

    // TODO-CASE every line that holds a forbidden text is reported once for each text on it
    @Test
    void everyLineWithAForbiddenTextIsFound(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("notes.md"), "Acme and acme\nplain\nAcme, Acme\n");

        assertThat(SourceRules.forbiddenText(List.of(file), Pattern.compile("(?i)\\bacme\\b"))).containsExactly(
                file + ":1: contains Acme", file + ":1: contains acme", file + ":3: contains Acme");
    }

    // TODO-CASE a script that asks for the platform is found and what is installed beside it is not read
    @Test
    void theOperatingSystemRuleReadsScripts(@TempDir Path dir) throws IOException {
        // joined at run time so that this source file does not trip the rule it tests
        Path python = Files.writeString(dir.resolve("a.py"), "import sys\nx = sys.%s\n".formatted("platform"));
        Path module = Files.writeString(dir.resolve("b.mjs"), "const x = process." + "platform;\n");
        Path typed = Files.writeString(dir.resolve("c.ts"), "const x = os." + "type();\n");
        Path script = Files.writeString(dir.resolve("d.js"), "const x = os." + "platform ();\n");
        Files.writeString(dir.resolve("e.js"), "const macos = { name: 1 }; const y = macos." + "name;\n");
        Files.writeString(Files.createDirectories(dir.resolve("node_modules")).resolve("f.js"),
                "process." + "platform;\n");

        assertThat(SourceRules.operatingSystemDetection(dir)).hasSize(4)
                .anyMatch(p -> p.startsWith(python + ":2: ")).anyMatch(p -> p.startsWith(module + ":1: "))
                .anyMatch(p -> p.startsWith(typed + ":1: ")).anyMatch(p -> p.startsWith(script + ":1: "));
    }

    // TODO-CASE every way that a script, a build script or a source asks a shell or Gradle for the platform is found
    @Test
    void theOperatingSystemRuleReadsShellsAndGradle(@TempDir Path dir) throws IOException {
        int file = 0;
        for (String sample : platformQuestions()) {
            for (String ending : List.of(".sh", ".ps1", ".js")) {
                Path script = Files.writeString(dir.resolve("s" + file++ + ending), "x\n" + sample + "\n");
                assertThat(SourceRules.operatingSystemDetection(script)).as(ending + " " + sample)
                        .singleElement().asString().startsWith(script + ":2: ");
            }
        }
        for (String asked : List.of("un" + "ame", "$OS" + "TYPE", "Os." + "isFamily", "OperatingSystem" + ".current")) {
            for (String name : List.of("build.gradle", "build.gradle.kts", "Asks.java")) {
                Path build = Files.writeString(dir.resolve(name), "val x = \"" + asked + "\"\n");
                assertThat(SourceRules.operatingSystemDetection(build)).as(name + " " + asked).singleElement().asString()
                        .startsWith(build + ":1: ").contains(asked);
            }
        }
        Path clean = Files.writeString(dir.resolve("clean.sh"),
                "uname_of_user=x\necho \"$HOSTTYPE\" getOSVersionName $environment:OSX\n");
        assertThat(SourceRules.operatingSystemDetection(clean)).isEmpty();
    }

    /** One line for every way to ask; joined at run time so that this source file does not trip the rule it tests. */
    private static List<String> platformQuestions() {
        String os = "os";
        return List.of("if " + os + ".name == 'nt':", "if sys." + "platform == 'win32':",
                "process." + "platform === 'win32'", os + ".platform() === 'win32'", os + ".type() === 'Windows_NT'",
                "platform." + "system() == 'Windows'", "platform." + "platform().startswith('Win')",
                "System.getProperty('" + os + ".name')", "OperatingSystem" + ".current().is" + "Windows()",
                "Os." + "isFamily('windows')", "case \"$(un" + "ame -s)\" in", "if [ \"$OS" + "TYPE\" = msys ]; then",
                "if [ \"${OS" + "TYPE}\" = msys ]; then", "if ($Is" + "Windows) {", "if ($is" + "Linux) {",
                "if ($Is" + "MacOS) {", "if ($env" + ":OS -eq 'Windows_NT') {", "[Environment]::OS" + "Version",
                "[RuntimeInformation]::IsOS" + "Platform([OSPlatform]::Linux)");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0195")
    void theJavaFilesOfAFolderAreListed(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(Files.createDirectories(dir.resolve("b")).resolve("B.java"), "class B { }");
        Path other = Files.writeString(dir.resolve("A.java"), "class A { }");
        Files.writeString(dir.resolve("notes.txt"), "x");

        assertThat(SourceRules.javaFiles(dir)).containsExactly(other, file);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0196")
    void aRuleWithoutAFileToReadFails(@TempDir Path dir) {
        assertThatThrownBy(() -> SourceRules.operatingSystemDetection(dir)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.injectionAnnotations(dir)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.forbiddenText(List.of(), Pattern.compile("--add-opens")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.forbiddenText(List.of(dir.resolve("build.gradle.kts")), Pattern.compile("")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceRules.operatingSystemDetection(dir.resolve("missing")))
                .isInstanceOf(UncheckedIOException.class);
    }
}
