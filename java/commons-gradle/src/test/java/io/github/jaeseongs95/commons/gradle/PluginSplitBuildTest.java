// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Each part of the {@code java-conventions} bundle applies alone, and what the bundle states can be switched off or is refused when it is wrong. */
@VeridgerKind("UNIT")
class PluginSplitBuildTest {
    @TempDir
    Path project;

    private GradleFixture build;

    @BeforeEach
    void writeTheBuild() throws IOException {
        build = new GradleFixture(project);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "split-fixture"
                """);
    }

    private void script(String plugin, String rest) throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.%s")
                }
                %s
                """.formatted(plugin, rest));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0465")
    void testIsolationAloneIsolatesTheTestTask() throws IOException {
        script("test-isolation", """
                val temporary = tasks.named<Test>("test").get().systemProperties["java.io.tmpdir"].toString().replace('\\\\', '/')
                val others = pluginManager.hasPlugin("jacoco")
                tasks.register("show") {
                    val line = "$temporary jacoco=$others"
                    doLast { println(line) }
                }
                """);

        String output = build.succeeds("show").getOutput();

        assertTrue(output.contains("isolated/test/tmp jacoco=false"), output);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0466")
    void compilerChecksAloneRefusesATurnedOffWarning() throws IOException {
        script("compiler-checks", """
                tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-nowarn") }
                """);

        var result = build.fails("check");

        assertSame(TaskOutcome.FAILED, GradleFixture.outcome(result, ":checkCompilerWarnings"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0467")
    void coverageAloneReportsCoverage() throws IOException {
        script("coverage", """
                val xml = tasks.named<JacocoReport>("jacocoTestReport").get().reports.xml.required.get()
                tasks.register("show") {
                    val line = "xml=$xml"
                    doLast { println(line) }
                }
                """);

        assertTrue(build.succeeds("show").getOutput().contains("xml=true"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0468")
    void aDefaultDependencyCanBeSwitchedOff() throws IOException {
        build.write("gradle.properties", "commons.java.lombok=false\ncommons.java.junit=false\n");
        script("java-conventions", """
                val names = listOf("compileOnly", "testImplementation", "testRuntimeOnly").flatMap { configurations.getByName(it).dependencies.map { d -> d.name } }
                tasks.register("show") {
                    val line = "dependencies $names"
                    doLast { println(line) }
                }
                """);

        String output = build.succeeds("show").getOutput();
        String line = output.lines().filter(text -> text.startsWith("dependencies ")).findFirst().orElseThrow();

        assertTrue(line.contains("jspecify"), line);
        assertTrue(!line.contains("lombok") && !line.contains("junit"), line);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0469")
    void aMisspelledSwitchAndASeedThatIsNoNumberAreRefused() throws IOException {
        script("java-conventions", "tasks.register(\"show\") { dependsOn(tasks.named<Test>(\"test\").get().path) }");

        String flag = build.fails("help", "-Pcommons.java.lombok=flase").getOutput();
        String seed = build.fails("show", "-Pcommons.test.seed=abc").getOutput();

        assertTrue(flag.contains("commons.java.lombok must be true or false, not 'flase'"), flag);
        assertTrue(seed.contains("commons.test.seed must be a whole number, not 'abc'"), seed);
    }
}
