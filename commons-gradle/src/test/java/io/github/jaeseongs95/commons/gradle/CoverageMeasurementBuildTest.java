// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
class CoverageMeasurementBuildTest {
    @TempDir
    static Path project;

    @TempDir
    static Path ledgerFolder;

    private static GradleFixture build;

    @BeforeAll
    static void writeTheBuild() throws IOException {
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
        build.write("gradle.properties", "group=example\n");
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

    private static boolean agentOfB(String... request) throws IOException {
        return agentOfB(true, request);
    }

    private static boolean agentOfB(boolean isolated, String... request) throws IOException {
        build.succeeds(Stream.concat(Stream.of(request), Stream.of("--rerun-tasks", "-Dorg.gradle.isolated-projects=" + isolated, "-Pcommons.heap.ledger=true",
                "-Pcommons.build.heapLimitMiB=4096", "-Pcommons.heap.ledgerDir=" + ledgerFolder)).toArray(String[]::new));
        String arguments = Files.readString(build.resolve("b/build/test-results/test/TEST-PlainTest.xml")).lines().filter(line -> line.contains("jvm arguments")).findFirst().orElseThrow();
        return arguments.contains("jacocoagent");
    }

    @Test
    void theAgentIsOffInABuildThatReadsNoCoverage() throws IOException {
        assertFalse(agentOfB(":b:test"));
    }

    @Test
    void aReportOfAnyModuleTurnsTheAgentOn() throws IOException {
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport"));
    }

    @Test
    void theChoiceIsTheSameWithoutIsolatedProjects() throws IOException {
        assertFalse(agentOfB(false, ":b:test"));
        assertTrue(agentOfB(false, ":b:test", ":a:jacocoTestReport"));
        assertTrue(agentOfB(false, ":b:test", "-Pcommons.coverage=true"));
    }

    @Test
    void theAgentIsOnWhenItIsStated() throws IOException {
        assertTrue(agentOfB(":b:test", "-Pcommons.coverage=true"));
    }

    @Test
    void explicitCoverageModulesAndExclusionsWorkInHeterogeneousBuilds() throws IOException {
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport", "-Pcommons.coverage.modules=:a,:b"));
        assertTrue(agentOfB(":b:test", ":a:jacocoTestReport", "-Pcommons.coverage.excludedModules=:plain"));
    }
}
