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
    void prepareFoldersRefusesSymlinkOrJunctionAtBuildAncestorIsolatedRootTaskRootIntermediateLeafAndDangling() throws Exception {
        Path projectDir = folder.resolve("proj");
        Files.createDirectories(projectDir);
        Files.writeString(projectDir.resolve("gradle.properties"), "commons.test.isolation.folders=APP_STATE:nested/state\n");
        Path outside = folder.resolve("outside-secret");
        Files.createDirectories(outside);
        Path sentinel = Files.writeString(outside.resolve("keep.txt"), "must-not-be-deleted");

        Project project = ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        JavaExec task = project.getTasks().register("probe", JavaExec.class).get();
        TestIsolation.isolate(project, task, project.getProviders().provider(() -> false));
        assertTrue(task.getEnvironment().containsKey("APP_STATE"), "configured nested isolated folder must be wired");

        Path buildDir = project.getLayout().getBuildDirectory().getAsFile().get().toPath();
        Path isolatedRoot = buildDir.resolve("isolated");
        Path taskRoot = isolatedRoot.resolve("probe");

        // 1. <projectDir>/build ancestor link -> outside
        LinkFixtures.directoryLink(buildDir, outside);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when build directory is a link");
        Files.delete(buildDir);

        // 2. <projectDir>/build/isolated (isolatedRoot) link -> outside
        Files.createDirectories(buildDir);
        LinkFixtures.directoryLink(isolatedRoot, outside);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when isolatedRoot is a link");
        Files.delete(isolatedRoot);

        // 3. taskRoot link -> outside
        Files.createDirectories(isolatedRoot);
        LinkFixtures.directoryLink(taskRoot, outside);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when taskRoot is a link");
        Files.delete(taskRoot);

        // 4. Intermediate segment (nested/state -> nested is a link to outside)
        Files.createDirectories(taskRoot);
        Path nestedLink = taskRoot.resolve("nested");
        LinkFixtures.directoryLink(nestedLink, outside);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when intermediate segment is a link");
        Files.delete(nestedLink);

        // 5. Leaf folder link -> outside
        Path tmpLink = taskRoot.resolve("tmp");
        LinkFixtures.directoryLink(tmpLink, outside);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when leaf isolated folder is a link");
        Files.delete(tmpLink);

        // 6. Dangling directory link/junction (target deleted after link creation)
        Path vanishedTarget = folder.resolve("vanished-target");
        Files.createDirectories(vanishedTarget);
        LinkFixtures.directoryLink(tmpLink, vanishedTarget);
        Files.delete(vanishedTarget);
        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "sentinel remains intact when dangling link is rejected");
    }
}
