// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** A module that applies {@code io.github.jaeseongs95.commons.java-conventions} does not compile a source the compiler warns of. */
@VeridgerKind("CLI")
class CompilerWarningsBuildTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-CLI-0001")
    void aSourceWithAWarningFailsTheBuildOfAModuleWithTheConventions() throws IOException {
        GradleFixture build = new GradleFixture(folder);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "warnings-fixture"
                include("module")
                """);
        build.write("gradle.properties", "group=example\n");
        build.write("module/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                """);
        // The same source without the raw type compiles, so what fails the second build is the warning.
        build.write("module/src/main/java/Sample.java", "class Sample {\n    java.util.List<String> values;\n}\n");
        build.succeeds(":module:compileJava");

        build.write("module/src/main/java/Sample.java", "class Sample {\n    java.util.List values;\n}\n");
        BuildResult result = build.fails(":module:compileJava");

        assertEquals(TaskOutcome.FAILED, GradleFixture.outcome(result, ":module:compileJava"));
        assertTrue(result.getOutput().contains("[rawtypes]") && result.getOutput().contains("-Werror"), result.getOutput());
    }
}
