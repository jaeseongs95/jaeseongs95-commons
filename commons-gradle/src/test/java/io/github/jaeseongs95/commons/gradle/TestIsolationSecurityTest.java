// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.tasks.JavaExec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Security boundary tests for {@link TestIsolation}: isolated directories refuse links and reparse points before cleanup. */
@VeridgerKind("SEC")
class TestIsolationSecurityTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-SEC-0019")
    void prepareFoldersRefusesSymlinkOrJunctionAtTaskRootOrIntermediateOrLeafAndPreservesOutsideTarget() throws Exception {
        Path projectDir = folder.resolve("proj");
        Files.createDirectories(projectDir);
        Path outside = folder.resolve("outside-secret");
        Files.createDirectories(outside);
        Path sentinel = Files.writeString(outside.resolve("keep.txt"), "must-not-be-deleted");

        Project project = ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        JavaExec task = project.getTasks().register("probe", JavaExec.class).get();
        TestIsolation.isolate(project, task, project.getProviders().provider(() -> false));

        Path isolatedRoot = project.getLayout().getBuildDirectory().dir("isolated").get().getAsFile().toPath();
        Files.createDirectories(isolatedRoot);
        Path taskRoot = isolatedRoot.resolve("probe");
        LinkFixtures.directoryLink(taskRoot, outside);

        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when taskRoot is a link");

        Files.delete(taskRoot);
        Files.createDirectories(taskRoot);
        Path tmpLink = taskRoot.resolve("tmp");
        LinkFixtures.directoryLink(tmpLink, outside);

        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when leaf isolated folder is a link");
    }
}
