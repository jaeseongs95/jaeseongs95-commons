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

/**
 * The checks of the notices, the trust rules and the run time class path, and the summary of the test times, in a real build of one module whose only library is one this test writes into a
 * folder repository.
 */
@VeridgerKind("UNIT")
class BuildChecksBuildTest {
    @TempDir
    Path project;

    private GradleFixture build;

    @BeforeEach
    void writeTheBuild() throws IOException {
        build = new GradleFixture(project);
        build.write("settings.gradle.kts", "rootProject.name = \"checks-fixture\"\n");
        build.write("repo/org/example/lib/1.0/lib-1.0.pom", """
                <project><modelVersion>4.0.0</modelVersion><groupId>org.example</groupId><artifactId>lib</artifactId><version>1.0</version></project>
                """);
        build.write("repo/org/example/lib/1.0/lib-1.0.jar", "not read");
        build.write("repo/org/example/lib/1.0/lib-1.0-sources.jar", "not read");
    }

    private void script(String plugin, String dependency) throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.%s")
                }
                group = "product"
                repositories { maven { url = uri("repo") } }
                dependencies { implementation("%s") }
                """.formatted(plugin, dependency));
    }

    // TODO-CASE verifyRuntimeClasspath, part of check, fails on a forbidden module that reaches the run time class path.
    @Test
    void aForbiddenModuleOnTheRunTimeClassPathFailsTheBuild() throws IOException {
        script("runtime-classpath", "org.example:lib:1.0");

        build.write("gradle.properties", "commons.runtimeClasspath.forbidden=org.example:lib\n");
        var result = build.fails("verifyRuntimeClasspath");

        assertTrue(result.getOutput().contains("forbidden runtime dependencies: [:: org.example:lib:1.0]"), result.getOutput());
    }

    // TODO-CASE checkThirdPartyNotices fails until the notices state the license and name every group.
    @Test
    void theNoticesMustStateTheLicenseAndNameEveryGroup() throws IOException {
        script("third-party-notices", "org.example:lib:1.0");
        build.write("gradle.properties", "commons.notices.license=Example-1.0\n");
        build.write("THIRD_PARTY_NOTICES.md", "Example-1.0\n");

        var missing = build.fails("checkThirdPartyNotices");
        assertTrue(missing.getOutput().contains("is missing runtime dependency groups: [org.example]"), missing.getOutput());

        build.write("THIRD_PARTY_NOTICES.md", "Example-1.0\norg.example\n");
        var complete = build.succeeds("checkThirdPartyNotices");
        assertTrue(GradleFixture.outcome(complete, ":checkThirdPartyNotices") == TaskOutcome.SUCCESS, complete.getOutput());
    }

    // TODO-CASE verifyTrustedArtifactsOffClasspath fails when a file a trust rule matches is resolved.
    @Test
    void aResolvedFileThatATrustRuleMatchesFailsTheBuild() throws IOException {
        script("trusted-artifacts", "org.example:lib:1.0:sources");
        build.write("gradle/verification-metadata.xml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
                   <configuration>
                      <verify-metadata>false</verify-metadata>
                      <verify-signatures>false</verify-signatures>
                      <trusted-artifacts><trust file=".*-sources[.]jar" regex="true"/></trusted-artifacts>
                   </configuration>
                </verification-metadata>
                """);

        var result = build.fails("verifyTrustedArtifactsOffClasspath");

        assertTrue(result.getOutput().contains("lib-1.0-sources.jar"), result.getOutput());
        assertTrue(result.getOutput().contains("were resolved"), result.getOutput());
    }

    // TODO-CASE testTimeSummary writes the times of the results that a test run left in a module.
    @Test
    void theSummaryReadsTheResultsOfTheModules() throws IOException {
        build.write("settings.gradle.kts", "rootProject.name = \"checks-fixture\"\ninclude(\"store\")\n");
        build.write("store/build.gradle.kts", "");
        build.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.test-time-summary")
                }
                """);
        build.write("store/build/test-results/test/TEST-example.StoreTest.xml", """
                <testsuite name="example.StoreTest" tests="1" skipped="0" failures="0" errors="0" timestamp="2027-01-01T00:00:00Z" time="2.5"/>
                """);

        String output = build.succeeds("testTimeSummary").getOutput();

        assertTrue(output.contains("2.5  store:test example.StoreTest"), output);
    }
}
