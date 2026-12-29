// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The check of the Sonar analysis reads the properties the sonar task computes, in a small real build that applies the Sonar wiring to its root: a property given on the command line
 * is in those properties and in no sonar block, so a check that read the blocks would not see it
 * (<a href="https://docs.sonarsource.com/sonarqube-server/latest/analyzing-source-code/scanners/sonarscanner-for-gradle/">SonarScanner for Gradle</a>, analysis properties). No test
 * runs, so there is no coverage report and the check fails in both runs; what differs is what it says of {@code sonar.tests}.
 *
 * <pre>
 * Case                   Input                          The check says that sonar.tests does not name a build-logic test
 * the plugin's own       none                           no
 * overridden             -Dsonar.tests=elsewhere        yes
 * </pre>
 */
class SonarWiringBuildTest {
    @TempDir
    static Path project;

    @Test
    void theCheckReadsThePropertiesTheSonarTaskComputes() throws IOException {
        GradleFixture build = new GradleFixture(project);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "sonar-fixture"
                includeBuild("build-logic")
                include("tests")
                """);
        build.write("gradle.properties", "group=example\ncommons.sonar.buildLogicTestsModule=:tests\n");
        build.write("build-logic/settings.gradle.kts", "rootProject.name = \"build-logic\"\n");
        build.write("build-logic/build.gradle.kts", """
                plugins {
                    `java-library`
                }
                group = "example"
                """);
        build.write("build-logic/src/main/java/Held.java", "public class Held {\n}\n");
        build.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.sonar-wiring")
                }
                """);
        build.write("tests/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                """);
        build.write("build-logic/src/test/java/HeldTest.java", "class HeldTest {\n}\n");
        String refusal = BuildLogicCoverageCheck.TESTS + " does not name";

        BuildResult own = build.fails("checkBuildLogicCoverage");
        BuildResult overridden = build.fails("checkBuildLogicCoverage", "-Dsonar.tests=elsewhere");

        // The scanner brings in the marker of every module, which turns the module's JaCoCo agent on.
        BuildResult planned = build.succeeds("sonar", "--dry-run");

        assertTrue(planned.getOutput().contains(":tests:coverageRequested SKIPPED"), planned.getOutput());
        assertFalse(own.getOutput().contains(refusal), own.getOutput());
        assertTrue(overridden.getOutput().contains(refusal), overridden.getOutput());
    }
}
