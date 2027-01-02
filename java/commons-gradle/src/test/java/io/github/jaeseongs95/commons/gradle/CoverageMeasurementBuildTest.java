// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * When a module's test JVM has the JaCoCo agent, in a real build of two modules under <a href="https://docs.gradle.org/current/userguide/isolated_projects.html">isolated projects</a>, with the
 * heap ledger on: a build in which a project reads the tasks of another fails there, so every case that succeeds also shows that none does.
 *
 * <pre>
 * Case                                        Request                                      The agent in the test JVM of b
 * no report                                   :b:test                                      off
 * the report of another module                :b:test :a:jacocoTestReport                  on
 * stated                                      :b:test -Pcommons.coverage=true              on
 * </pre>
 *
 * <p>The same holds in a build without isolated projects.
 */
@VeridgerKind("CLI")
class CoverageMeasurementBuildTest {
    @TempDir
    Path project;

    @TempDir
    Path ledgerFolder;

    private GradleFixture build;

    @BeforeEach
    void writeTheBuild() throws IOException {
        build = new GradleFixture(project);
        build.write("settings.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.heap-ledger-guard")
                }
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "coverage-fixture"
                include("a", "b", "plain")
                """);
        build.write("gradle.properties", "group=example\ncommons.coverage.modules=:a,:b\n");
        build.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.heap-ledger")
                }
                """);
        build.write("plain/build.gradle.kts", """
                plugins {
                    base
                }
                """);
        for (String module : new String[] {"a", "b"}) {
            build.write(module + "/build.gradle.kts", """
                    plugins {
                        java
                        id("io.github.jaeseongs95.commons.java-conventions")
                    }
                    """);
            build.write(module + "/src/test/java/PlainTest.java", """
                    import java.lang.management.ManagementFactory;
                    import org.junit.jupiter.api.Test;

                    class PlainTest {
                        @Test
                        void runs() {
                            System.out.println("jvm arguments " + ManagementFactory.getRuntimeMXBean().getInputArguments());
                        }
                    }
                    """);
        }
    }

    private boolean agentOfB(String... request) throws IOException {
        return agentOfB(true, request);
    }

    private boolean agentOfB(boolean isolated, String... request) throws IOException {
        build.succeeds(Stream.concat(Stream.of(request), Stream.of("--rerun-tasks", "-Dorg.gradle.isolated-projects=" + isolated, "-Pcommons.heap.ledger=true",
                "-Pcommons.build.heapLimitMiB=4096", "-Pcommons.heap.ledgerDir=" + ledgerFolder)).toArray(String[]::new));
        String arguments = Files.readString(build.resolve("b/build/test-results/test/TEST-PlainTest.xml")).lines().filter(line -> line.contains("jvm arguments")).findFirst().orElseThrow();
        return arguments.contains("jacocoagent");
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0037")
    void theAgentIsOffInABuildThatReadsNoCoverage() throws IOException {
        assertFalse(agentOfB(":b:test"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0038")
    void aReportOfAnyModuleTurnsTheAgentOn() throws IOException {
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0039")
    void theChoiceIsTheSameWithoutIsolatedProjects() throws IOException {
        assertFalse(agentOfB(false, ":b:test"));
        assertTrue(agentOfB(false, ":b:test", ":a:jacocoTestReport"));
        assertTrue(agentOfB(false, ":b:test", "-Pcommons.coverage=true"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0040")
    void theAgentIsOnWhenItIsStated() throws IOException {
        assertTrue(agentOfB(":b:test", "-Pcommons.coverage=true"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0041")
    void explicitCoverageModulesAndExclusionsWorkInHeterogeneousBuilds() throws IOException {
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport", "-Pcommons.coverage.modules=:a,:b"));
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport", "-Pcommons.coverage.modules=:a,:b,:plain", "-Pcommons.coverage.excludedModules=:plain"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0003")
    void singleProjectBuildWithoutCoverageModulesTurnsJacocoAgentOn(@TempDir Path singleDir) throws IOException {
        GradleFixture single = new GradleFixture(singleDir);
        single.write("settings.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.heap-ledger-guard")
                }
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "single-coverage-fixture"
                """);
        single.write("gradle.properties", "group=example\n");
        single.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                """);
        single.write("src/test/java/SinglePlainTest.java", """
                import java.lang.management.ManagementFactory;
                import org.junit.jupiter.api.Test;

                class SinglePlainTest {
                    @Test
                    void runs() {
                        System.out.println("jvm arguments " + ManagementFactory.getRuntimeMXBean().getInputArguments());
                    }
                }
                """);

        single.succeeds(":test", ":jacocoTestReport", "--rerun-tasks", "-Dorg.gradle.isolated-projects=true",
                "-Pcommons.heap.ledger=true", "-Pcommons.build.heapLimitMiB=4096", "-Pcommons.heap.ledgerDir=" + ledgerFolder);
        String arguments = Files.readString(single.resolve("build/test-results/test/TEST-SinglePlainTest.xml"))
                .lines().filter(line -> line.contains("jvm arguments")).findFirst().orElseThrow();
        assertTrue(arguments.contains("jacocoagent"), "single-project build must activate JaCoCo agent when jacocoTestReport is requested: " + arguments);
    }
}
