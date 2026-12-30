// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.tasks.JavaExec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * The isolation of a task that runs test classes ({@link TestIsolation}): what its environment no longer holds, where its folders are, and what preparing them does before the task runs. The
 * variables are put on the task, so the environment of the machine that runs this test decides nothing.
 */
@VeridgerKind("CLI")
class TestIsolationTest {
    @TempDir
    Path folder;

    @Test
    void theSessionIsNotSeenAndTheFoldersOfTheTaskAreEmptiedAndPrivateBeforeItRuns() throws IOException {
        Project project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
        JavaExec task = project.getTasks().register("probe", JavaExec.class).get();
        task.environment("CLAUDE_SESSION_PROBE", "session");
        task.environment("commons_server_probe", "product");
        task.environment("UNRELATED_PROBE", "kept");
        task.environment("Tmp", "elsewhere");

        TestIsolation.isolate(project, task, project.getProviders().provider(() -> true));

        Map<String, Object> environment = task.getEnvironment();
        assertFalse(environment.containsKey("CLAUDE_SESSION_PROBE"));
        assertFalse(environment.containsKey("commons_server_probe"));
        assertEquals("kept", environment.get("UNRELATED_PROBE"));
        assertFalse(environment.containsKey("Tmp"), "a variable that differs in case alone stays beside TMP");
        File root = project.getLayout().getBuildDirectory().dir("isolated").get().getAsFile();
        Path temporary = new File(root, "probe/tmp").toPath();
        assertEquals(temporary.toString(), environment.get("TMP"));
        assertEquals(new File(root, "probe/home").getAbsolutePath(), environment.get("HOME"));
        // Gradle keeps java.io.tmpdir apart from the other system properties (JvmOptions.IMMUTABLE_SYSTEM_PROPERTIES) and passes it as a JVM argument.
        assertTrue(task.getAllJvmArgs().contains("-Djava.io.tmpdir=" + temporary), task.getAllJvmArgs().toString());

        Files.createDirectories(temporary);
        Path leftover = Files.writeString(temporary.resolve("leftover"), "of an earlier run");
        task.getActions().getFirst().execute(task);

        assertFalse(Files.exists(leftover));
        assertTrue(Files.isDirectory(temporary));
        if (Files.getFileStore(temporary).supportsFileAttributeView("posix")) {
            assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(temporary));
        } else {
            var access = Files.getFileAttributeView(temporary, AclFileAttributeView.class).getAcl();
            assertEquals(1, access.size(), access.toString());
            assertEquals(Files.getOwner(temporary), access.getFirst().principal());
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-CLI-0002")
    @ValueSource(strings = {"", "   ", ".", "..", "../escape", "nested/../../escape", "/etc/passwd", "\\\\server\\share", "C:\\evil", "a:b"})
    void isolatedFoldersRejectTraversalAbsoluteAndInvalidPaths(String relative) {
        File taskRoot = folder.resolve("isolated/probe").toFile();
        assertThrows(GradleException.class, () -> TestIsolation.resolveIsolatedFolder("commons.test.isolation.folders", taskRoot, relative));
    }

    @Test
    void isolatedFoldersAcceptSafeRelativePathsUnderTaskRoot() {
        File taskRoot = folder.resolve("isolated/probe").toFile();
        File resolved = TestIsolation.resolveIsolatedFolder("commons.test.isolation.folders", taskRoot, "nested/state");
        assertEquals(taskRoot.toPath().toAbsolutePath().normalize().resolve("nested/state").toFile(), resolved);
    }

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
        createDirectoryLink(taskRoot, outside);

        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when taskRoot is a link");

        Files.delete(taskRoot);
        Files.createDirectories(taskRoot);
        Path tmpLink = taskRoot.resolve("tmp");
        createDirectoryLink(tmpLink, outside);

        assertThrows(GradleException.class, () -> task.getActions().getFirst().execute(task));
        assertTrue(Files.exists(sentinel), "outside target must not be deleted when leaf isolated folder is a link");
    }

    private static void createDirectoryLink(Path link, Path target) throws IOException {
        LinkFixtures.directoryLink(link, target);
    }
}
