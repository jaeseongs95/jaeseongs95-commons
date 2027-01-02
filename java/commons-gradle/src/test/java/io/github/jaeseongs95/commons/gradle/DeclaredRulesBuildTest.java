// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The checks and the settings of {@code io.github.jaeseongs95.commons.java-conventions} in a real build of one module with test fixtures.
 *
 * <pre>
 * Case                        Input                                                 Expected
 * version of a BOM library    on the compile class path of the fixtures alone       checkManagedVersions fails and names it
 * the same with a CVE         because("CVE-...")                                    checkManagedVersions succeeds
 * warnings turned off         options.isWarnings = false                            checkCompilerWarnings fails and names the task
 * constraint with a reason    commons.java.constraints and java.because             the resolution shows the reason
 * entry without a separator   constraints, isolation folders, isolation variables   the build fails and names the property
 * </pre>
 */
@VeridgerKind("CLI")
class DeclaredRulesBuildTest {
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
                rootProject.name = "rules-fixture"
                include("module")
                """);
        build.write("gradle.properties", "group=example\n");
        build.write("module/build.gradle.kts", """
                plugins {
                    `java-library`
                    `java-test-fixtures`
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                val stated = providers.gradleProperty("stated").orNull
                dependencies {
                    if (stated == "fixtures") {
                        testFixturesCompileOnly("org.apache.commons:commons-lang3:3.12.0")
                    }
                    if (stated == "cve") {
                        testFixturesCompileOnly("org.apache.commons:commons-lang3:3.18.0") {
                            because("CVE-2025-48924: fixed in 3.18.0")
                        }
                    }
                }
                if (stated == "warnings") {
                    tasks.compileJava {
                        options.isWarnings = false
                    }
                }
                """);
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0042")
    void aVersionStatedForTheFixturesAloneThatABomManagesIsRefused() {
        BuildResult result = build.fails(":module:checkManagedVersions", "-Pstated=fixtures");

        assertEquals(TaskOutcome.FAILED, GradleFixture.outcome(result, ":module:checkManagedVersions"));
        assertTrue(result.getOutput().contains("- org.apache.commons:commons-lang3:3.12.0"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0043")
    void aVersionThatNamesItsCveIsAccepted() {
        BuildResult result = build.succeeds(":module:checkManagedVersions", "-Pstated=cve");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, ":module:checkManagedVersions"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0044")
    void aCompileTaskWithItsWarningsOffIsRefused() {
        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(build.succeeds(":module:checkCompilerWarnings"), ":module:checkCompilerWarnings"));

        BuildResult result = build.fails(":module:checkCompilerWarnings", "-Pstated=warnings");

        assertTrue(result.getOutput().contains(":module:compileJava: options.isWarnings = false turns off the warnings"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0045")
    void aStatedConstraintCarriesItsReason() {
        BuildResult result = build.succeeds(":module:dependencyInsight", "--dependency", "checker-qual", "--configuration", "compileClasspath",
                "-Pcommons.java.constraints=implementation:checker-qual", "-Pcommons.java.because.checker-qual=held-for-this-check");

        assertTrue(result.getOutput().contains("held-for-this-check"), result.getOutput());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-CLI-0046")
    @CsvSource({"commons.java.constraints, configuration:alias", "commons.test.isolation.folders, NAME:value", "commons.test.isolation.environment, NAME=value"})
    void anEntryWithoutItsSeparatorIsRefused(String property, String form) {
        BuildResult result = build.fails(":module:test", "--dry-run", "-P" + property + "=unseparated");

        assertTrue(result.getOutput().contains(property + " lists entries as " + form + ", not 'unseparated'"), result.getOutput());
        assertFalse(result.getOutput().contains(":module:test SKIPPED"), result.getOutput());
    }
}
