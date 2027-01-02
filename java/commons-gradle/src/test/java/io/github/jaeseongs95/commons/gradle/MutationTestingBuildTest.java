// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * What {@code io.github.jaeseongs95.commons.mutation-testing} states for PIT, in a real build with the property prefix {@code product}: {@code core}, {@code app} (which depends on it) and the
 * database module {@code store}. No mutant is run: a task of each module prints what PIT would be given.
 *
 * <pre>
 * Case                        Input                                   Expected
 * what is mutated             product.pitest.classes                  targets and tests; the classes and sources of core beside those of app
 * narrowed on the command     -Ppitest.targetClasses                  the command line's targets; the tests stay those of the property
 * the mutant JVM              product.test.heap, excludedTags         that heap, the folders of the pitest task, no JaCoCo agent; the tags and the migration tag excluded
 * not asked for               no pitest task name, no -Ppitest        the PIT plugin is not applied
 * stated by the module        mutationTesting { threads }             that number
 * database module             database-tests                          one mutant JVM at a time, and no run without a database
 * catalog without versions    no version pit                          the build fails and names the version
 * </pre>
 */
@VeridgerKind("CLI")
class MutationTestingBuildTest {
    private static final String SHOW = """
            val pit = tasks.named<info.solidsoft.gradle.pitest.PitestTask>("pitest").get()
            val minion = the<info.solidsoft.gradle.pitest.PitestPluginExtension>().jvmArgs.get()
            tasks.register("show") {
                val lines = listOf(
                    "targetClasses " + pit.targetClasses.get().sorted(),
                    "targetTests " + pit.targetTests.get().sorted(),
                    "excluded " + pit.excludedGroups.get().sorted(),
                    "threads " + pit.threads.get(),
                    "mutable " + pit.mutableCodePaths.files.joinToString(";") { it.invariantSeparatorsPath },
                    "sources " + pit.sourceDirs.files.joinToString(";") { it.invariantSeparatorsPath })
                doLast {
                    lines.forEach(::println)
                    minion.forEach { println("minion " + it) }
                }
            }
            """;

    @TempDir
    Path folder;

    private GradleFixture build(boolean versions) throws IOException {
        GradleFixture build = new GradleFixture(folder);
        if (versions) {
            Path catalog = build.resolve("gradle/libs.versions.toml");
            build.write("gradle/libs.versions.toml", Files.readString(catalog).replaceFirst("(?m)^\\[versions]$", "[versions]\npit = \"1.19.1\"\npitJunit5 = \"1.2.2\""));
        }
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "mutation-fixture"
                include("core", "app", "store")
                """);
        build.write("gradle.properties", """
                group=example
                pitest=true
                commons.propertyPrefix=product
                product.pitest.classes=example.*, other.*
                product.pitest.excludedTags=slow,paid
                product.test.heap=384m
                """);
        build.write("core/build.gradle.kts", """
                plugins {
                    `java-library`
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                """);
        build.write("core/src/main/java/example/Core.java", "package example;\n\npublic class Core {\n}\n");
        build.write("app/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                    id("io.github.jaeseongs95.commons.mutation-testing")
                }
                dependencies {
                    implementation(project(":core"))
                }
                """ + SHOW);
        build.write("app/src/main/java/example/App.java", "package example;\n\nclass App {\n}\n");
        build.write("store/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                    id("io.github.jaeseongs95.commons.database-tests")
                    id("io.github.jaeseongs95.commons.mutation-testing")
                }
                """ + SHOW);
        build.write("store/src/main/java/example/Store.java", "package example;\n\nclass Store {\n}\n");
        build.write("store/src/test/java/StoreTest.java", "class StoreTest {\n}\n");
        return build;
    }

    private static String line(BuildResult result, String start) {
        return result.getOutput().lines().filter(line -> line.startsWith(start + " ")).findFirst().orElseThrow(() -> new AssertionError("no line " + start + ": " + result.getOutput()));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0053")
    void theModulesTheTestsRunAreMutatedAndTheMutantJvmIsIsolatedAsATestJvmIs() throws IOException {
        BuildResult result = build(true).succeeds(":app:show");

        assertEquals("targetClasses [example.*, other.*]", line(result, "targetClasses"));
        assertEquals("targetTests [example.*, other.*]", line(result, "targetTests"));
        assertEquals("excluded [dbms-migration, paid, slow]", line(result, "excluded"));
        assertEquals("threads 2", line(result, "threads"));
        assertTrue(line(result, "mutable").contains("/core/build/classes/java/main"), line(result, "mutable"));
        assertTrue(line(result, "mutable").contains("/app/build/classes/java/main"), line(result, "mutable"));
        assertTrue(line(result, "sources").contains("/core/src/main/java"), line(result, "sources"));
        String minion = String.join("\n", result.getOutput().lines().filter(line -> line.startsWith("minion ")).toList());
        assertTrue(minion.contains("minion -Xmx384m"), minion);
        assertTrue(minion.contains("minion -Dstdout.encoding=UTF-8"), minion);
        assertTrue(minion.contains("isolated" + File.separator + "pitest" + File.separator + "tmp"), minion);
        assertFalse(minion.contains("isolated" + File.separator + "test" + File.separator), "a folder of the test task reaches the mutants: " + minion);
        assertFalse(minion.contains("jacocoagent"), minion);
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0054")
    void theCommandLineNarrowsWhatIsMutated() throws IOException {
        BuildResult result = build(true).succeeds(":app:show", "-Ppitest.targetClasses=example.App");

        assertEquals("targetClasses [example.App]", line(result, "targetClasses"));
        assertEquals("targetTests [example.*, other.*]", line(result, "targetTests"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0055")
    void theMutantsOfADatabaseModuleRunOneAtATimeAndNotWithoutADatabase() throws IOException {
        GradleFixture build = build(true);

        assertEquals("threads 1", line(build.succeeds(":store:show"), "threads"));
        BuildResult result = build.fails(":store:pitest");

        assertEquals(TaskOutcome.FAILED, GradleFixture.outcome(result, ":store:pitest"));
        assertTrue(result.getOutput().contains("pitest needs a database and none is given: missing -Pproduct.test.database.url"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0056")
    void aCatalogWithoutTheVersionOfPitIsRefused() throws IOException {
        BuildResult result = build(false).fails("help");

        assertTrue(result.getOutput().contains("Version catalog 'libs' has no version pit"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0023")
    void thePitPluginIsAppliedOnlyWhenAsked() throws IOException {
        GradleFixture build = build(true);
        // The script of store names types of the PIT plugin, which a build that does not ask for a run does not have.
        build.write("store/build.gradle.kts", "");
        build.write("app/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.mutation-testing")
                }
                val applied = pluginManager.hasPlugin("info.solidsoft.pitest")
                tasks.register("applied") {
                    val line = "pit $applied"
                    doLast { println(line) }
                }
                """);

        assertEquals("pit false", line(build.succeeds(":app:applied", "-Ppitest=false"), "pit"));
        assertEquals("pit true", line(build.succeeds(":app:applied"), "pit"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0024")
    void theModuleStatesTheNumberOfMutantJvms() throws IOException {
        GradleFixture build = build(true);
        build.write("app/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.mutation-testing")
                }
                mutationTesting {
                    threads = 5
                }
                """ + SHOW);

        assertEquals("threads 5", line(build.succeeds(":app:show"), "threads"));
    }
}
