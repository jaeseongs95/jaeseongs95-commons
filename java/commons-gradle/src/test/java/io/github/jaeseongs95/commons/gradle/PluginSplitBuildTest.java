// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

    // TODO-CASE test-isolation alone isolates the test task and applies no other convention.
    @Test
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

    // TODO-CASE compiler-checks alone fails check when a compile task turns a warning off.
    @Test
    void compilerChecksAloneRefusesATurnedOffWarning() throws IOException {
        script("compiler-checks", """
                tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-nowarn") }
                """);

        var result = build.fails("check");

        assertTrue(GradleFixture.outcome(result, ":checkCompilerWarnings") == TaskOutcome.FAILED, result.getOutput());
    }

    // TODO-CASE coverage alone registers the XML coverage report without the conventions.
    @Test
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

    // TODO-CASE A default dependency of java-conventions is left out when its switch is false.
    @Test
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

    // TODO-CASE A switch that is neither true nor false and a seed that is no number are refused.
    @Test
    void aMisspelledSwitchAndASeedThatIsNoNumberAreRefused() throws IOException {
        script("java-conventions", "tasks.register(\"show\") { dependsOn(tasks.named<Test>(\"test\").get().path) }");

        String flag = build.fails("help", "-Pcommons.java.lombok=flase").getOutput();
        String seed = build.fails("show", "-Pcommons.test.seed=abc").getOutput();

        assertTrue(flag.contains("commons.java.lombok must be true or false, not 'flase'"), flag);
        assertTrue(seed.contains("commons.test.seed must be a whole number, not 'abc'"), seed);
    }
}
