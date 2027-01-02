// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * What a build states to the plugins and what the plugins then refuse or run again, each in a real build of one small module.
 */
@VeridgerKind("INT")
class BuildSettingsBuildTest {
    private static final String PASSWORD = "throwaway-test-password";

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
                buildCache {
                    local {
                        directory = file("build-cache")
                    }
                }
                rootProject.name = "settings-fixture"
                include("lib")
                """);
        build.write("lib/build.gradle.kts", """
                plugins {
                    java
                }
                """);
        build.write("gradle.properties", "commons.java.lombok=false\n");
    }

    private void conventions(String rest) throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                %s
                """.formatted(rest));
    }

    // TODO-CASE a switch that is neither true nor false is refused by its name, not read as off
    @ParameterizedTest
    @ValueSource(strings = {"coverage", "test.failFast", "test.parts"})
    void aSwitchThatIsNeitherTrueNorFalseIsRefused(String name) throws IOException {
        conventions("testSuites { part(\"testPart1\") { } }");

        String output = build.fails("help", "-Pcommons." + name + "=yes").getOutput();

        assertTrue(output.contains("commons." + name + " must be true or false, not 'yes'"), output);
    }

    // TODO-CASE a heap size that no JVM would take fails the configuration with the name of its property
    @ParameterizedTest
    @ValueSource(strings = {"test.heap", "test.childHeap", "exec.heap"})
    void aHeapSizeThatIsNoSizeIsRefusedWhenTheBuildIsConfigured(String name) throws IOException {
        conventions("");

        build.succeeds("help", "-Pcommons." + name + "=1G");
        String output = build.fails("help", "-Pcommons." + name + "=512mb").getOutput();

        assertTrue(output.contains("commons." + name + " must be a size such as 512m or 1g, not '512mb'"), output);
    }

    // TODO-CASE a number of the build that is no number is refused by the name of its property and keeps the parse failure as its cause
    @ParameterizedTest
    @ValueSource(strings = {"test.forks", "test.cpus", "heap.childrenFloorMiB", "build.heapLimitMiB", "heap.maxWaitMinutes"})
    void aNumberThatIsNoNumberIsRefusedAndKeepsTheCause(String name) throws IOException {
        conventions("");
        // The two numbers of the heap ledger are read only with the ledger on; the limit is then to be stated.
        List<String> arguments = new ArrayList<>(List.of("test", "--stacktrace", "-Pcommons." + name + "=two"));
        if (name.equals("build.heapLimitMiB") || name.equals("heap.maxWaitMinutes")) {
            arguments.add("-Pcommons.heap.ledger=true");
        }
        if (name.equals("heap.maxWaitMinutes")) {
            arguments.add("-Pcommons.build.heapLimitMiB=4096");
        }

        String output = build.fails(arguments.toArray(String[]::new)).getOutput();

        assertTrue(output.contains("commons." + name + " must be a "), output);
        assertTrue(output.contains("not 'two'"), output);
        assertTrue(output.contains("java.lang.NumberFormatException"), output);
    }

    // TODO-CASE a run time class path check with no rule fails and names the properties that state one
    @Test
    void aRunTimeClassPathCheckWithoutARuleFails() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.runtime-classpath")
                }
                """);

        String output = build.fails("verifyRuntimeClasspath").getOutput();

        assertTrue(output.contains("commons.runtimeClasspath.forbidden or commons.runtimeClasspath.forbiddenProjects"), output);
    }

    // TODO-CASE the run time class path check builds no jar of a project it depends on to read the names
    @Test
    void theRunTimeClassPathCheckBuildsNoProject() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.runtime-classpath")
                }
                dependencies { implementation(project(":lib")) }
                """);
        build.write("gradle.properties", "commons.runtimeClasspath.forbidden=org.example\n");

        BuildResult result = build.succeeds("verifyRuntimeClasspath");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, ":verifyRuntimeClasspath"));
        assertNull(result.task(":lib:compileJava"), result.getOutput());
        assertNull(result.task(":lib:jar"), result.getOutput());
    }

    // TODO-CASE a change of the root lombok.config compiles the classes again
    @Test
    void aChangedLombokConfigCompilesAgain() throws IOException {
        conventions("");
        build.write("src/main/java/Plain.java", "class Plain {\n}\n");
        build.write("lombok.config", "config.stopBubbling = true\n");
        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(build.succeeds("compileJava"), ":compileJava"));
        assertEquals(TaskOutcome.UP_TO_DATE, GradleFixture.outcome(build.succeeds("compileJava"), ":compileJava"));

        build.write("lombok.config", "config.stopBubbling = true\nlombok.accessors.fluent = true\n");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(build.succeeds("compileJava"), ":compileJava"));
    }

    // TODO-CASE the result of an isolated test task is not taken from the build cache that holds the classes of the same run
    @Test
    void aTestRunIsNeverTakenFromTheBuildCache() throws IOException {
        conventions("");
        build.write("src/test/java/PlainTest.java", """
                import org.junit.jupiter.api.Test;

                class PlainTest {
                    @Test
                    void runs() {
                    }
                }
                """);
        build.succeeds("test", "--build-cache");

        BuildResult again = build.succeeds("clean", "test", "--build-cache");

        assertEquals(TaskOutcome.FROM_CACHE, GradleFixture.outcome(again, ":compileTestJava"));
        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(again, ":test"));
    }

    // TODO-CASE the names a build withholds are added to the pipeline tokens, which stay withheld
    @Test
    void namingFurtherVariablesKeepsThePipelineTokensOut() throws IOException {
        build.write("gradle.properties", "commons.test.withheldEnvironment=MY_TOKEN\n");
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.test-isolation")
                }
                val probe = tasks.register<JavaExec>("probe") {
                    environment("GITHUB_TOKEN", "x")
                    environment("MY_TOKEN", "x")
                    environment("KEPT_VALUE", "y")
                    io.github.jaeseongs95.commons.gradle.WithheldEnvironment.remove(project, this)
                }.get()
                tasks.register("show") {
                    val line = listOf("GITHUB_TOKEN", "MY_TOKEN", "KEPT_VALUE").joinToString(" ") { "$it=${probe.environment.containsKey(it)}" }
                    doLast { println(line) }
                }
                """);

        String output = build.succeeds("show").getOutput();

        assertTrue(output.contains("GITHUB_TOKEN=false MY_TOKEN=false KEPT_VALUE=true"), output);
    }

    // TODO-CASE signing runs again when the settings of the signature change although the jar does not
    @Test
    void anotherAliasSignsTheSameJarAgain() throws IOException, InterruptedException {
        Path keystore = project.resolve("test.p12");
        newKey(keystore, "first");
        newKey(keystore, "second");
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.compiler-checks")
                }
                tasks.register<io.github.jaeseongs95.commons.gradle.SignJarTask>("signJar") {
                    unsignedJar.set(tasks.jar.flatMap { it.archiveFile })
                    outputDirectory.set(layout.buildDirectory.dir("signed"))
                }
                """);
        String[] arguments = {"signJar", "-Pcommons.sign.keystore=" + keystore, "-Pcommons.sign.storepass=" + PASSWORD, "-Pcommons.sign.storetype=PKCS12"};

        build.succeeds(arguments[0], arguments[1], arguments[2], arguments[3], "-Pcommons.sign.alias=first");
        BuildResult again = build.succeeds(arguments[0], arguments[1], arguments[2], arguments[3], "-Pcommons.sign.alias=second");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(again, ":signJar"));
    }

    private void newKey(Path keystore, String alias) throws IOException, InterruptedException {
        Path log = project.resolve("keytool.log");
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keystore", keystore.toString(),
                "-storetype", "PKCS12", "-storepass", PASSWORD, "-alias", alias, "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=" + alias, "-validity", "2")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        assertEquals(0, keytool.waitFor(), Files.readString(log));
    }
}
