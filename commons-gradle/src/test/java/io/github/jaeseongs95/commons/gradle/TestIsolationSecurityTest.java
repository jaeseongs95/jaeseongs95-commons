// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.tasks.JavaExec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), buildDir, sentinel);
        Files.delete(buildDir);

        // 2. <projectDir>/build/isolated (isolatedRoot) link -> outside
        Files.createDirectories(buildDir);
        LinkFixtures.directoryLink(isolatedRoot, outside);
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), isolatedRoot, sentinel);
        Files.delete(isolatedRoot);

        // 3. taskRoot link -> outside
        Files.createDirectories(isolatedRoot);
        LinkFixtures.directoryLink(taskRoot, outside);
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), taskRoot, sentinel);
        Files.delete(taskRoot);

        // 4. Intermediate segment (nested/state -> nested is a link to outside)
        Files.createDirectories(taskRoot);
        Path nestedLink = taskRoot.resolve("nested");
        LinkFixtures.directoryLink(nestedLink, outside);
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), nestedLink, sentinel);
        Files.delete(nestedLink);

        // 5. Leaf folder link -> outside
        Path tmpLink = taskRoot.resolve("tmp");
        LinkFixtures.directoryLink(tmpLink, outside);
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), tmpLink, sentinel);
        Files.delete(tmpLink);

        // 6. Dangling directory link/junction (target deleted after link creation)
        Path vanishedTarget = folder.resolve("vanished-target");
        Files.createDirectories(vanishedTarget);
        LinkFixtures.directoryLink(tmpLink, vanishedTarget);
        Files.delete(vanishedTarget);
        assertRefusedAsLink(() -> task.getActions().getFirst().execute(task), tmpLink, sentinel);

        // 7. Reserved DOS/Windows device names rejected even when mixed with backslashes on POSIX, while ordinary prefixed names are accepted.
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "sub\\CON"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "sub/NUL.txt"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "CON .txt"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "COM1 .log"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "CONIN$"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "CONOUT$"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "COM0"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "LPT0"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "COM¹"));
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "LPT³"));
        assertDoesNotThrow(() -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "console"));
        assertDoesNotThrow(() -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "aux_dir"));
        assertDoesNotThrow(() -> TestIsolation.resolveIsolatedFolder("p", taskRoot.toFile(), "null_test"));
    }

    private static void assertRefusedAsLink(Runnable action, Path linkPath, Path sentinel) {
        GradleException thrown = assertThrows(GradleException.class, action::run);
        assertTrue(thrown.getMessage().contains("must not be a symbolic link or reparse point"), thrown.getMessage());
        assertNull(thrown.getCause(), "must be rejected directly as a link, not via an IOException fallback");
        assertTrue(Files.exists(sentinel), "outside target must not be deleted");
        assertDoesNotThrow(() -> Files.readAttributes(linkPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS),
                "the link itself must remain intact when rejected");
    }
}
