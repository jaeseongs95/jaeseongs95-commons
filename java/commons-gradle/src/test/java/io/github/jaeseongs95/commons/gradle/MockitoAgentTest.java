// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which argument the test JVM gets for Mockito: its own jar as an agent, and nothing in a module without it. */
@VeridgerKind("UNIT")
class MockitoAgentTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-UNIT-0953")
    void theJarOfMockitoOnTheClassPathIsAnAgentAndAModuleWithoutItHasNone() {
        Project project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
        Path core = folder.resolve("mockito-core-5.0.0.jar");
        List<Object> others = List.of(folder.resolve("mockito-junit-jupiter-5.0.0.jar"), folder.resolve("a.jar"));
        assertEquals(List.of("-javaagent:" + project.file(core)), MockitoAgent.on(project.files(others, core)).asArguments());
        assertEquals(List.of(), MockitoAgent.on(project.files(others)).asArguments());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0954")
    void theArgumentIsToldFromAnotherAgentByTheNameOfTheJar() {
        assertTrue(MockitoAgent.isArgument("-javaagent:" + folder.resolve("mockito-core-5.0.0.jar")));
        assertFalse(MockitoAgent.isArgument("-javaagent:" + folder.resolve("mockito-core-5/jacocoagent.jar") + "=destfile=a.exec"));
        assertFalse(MockitoAgent.isArgument("-Dagent=mockito-core-5.0.0.jar"));
    }
}
