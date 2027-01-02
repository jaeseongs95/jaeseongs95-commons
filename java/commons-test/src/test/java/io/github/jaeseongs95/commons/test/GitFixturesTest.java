// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A repository a test lays out is made with the fixture's own author and branch, whatever the machine's git settings say, and a failing git fails the test. */
@Timeout(180)
@VeridgerKind("INT")
class GitFixturesTest {
    @TempDir
    Path work;

    private final GitFixtures git = new GitFixtures("Fixture Author");

    @Test
    @VeridgerCase("CF-TC-INT-0104")
    void theCommitHasTheGivenAuthorOnTheMainBranch() throws Exception {
        git.init(work);
        Files.writeString(work.resolve("a.txt"), "line\n");
        git.git(work, "add", "a.txt");
        git.git(work, "commit", "-q", "-m", "first");

        assertEquals("ref: refs/heads/main", Files.readString(work.resolve(".git").resolve("HEAD")).strip());
        assertEquals("Fixture Author|test@example.invalid|Fixture Author", lastCommitIdentity());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0105")
    void aGitThatEndsWithAnErrorFailsTheTestWithWhatItPrinted() throws Exception {
        git.init(work);

        AssertionError failure = assertThrows(AssertionError.class, () -> git.git(work, "rev-parse", "--verify", "no-such-revision"));

        assertTrue(failure.getMessage().contains("no-such-revision"), failure.getMessage());
        assertTrue(failure.getMessage().contains("fatal"), "git's own words are in the failure: " + failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0106")
    void anAuthorIsRequired() {
        assertThrows(NullPointerException.class, () -> new GitFixtures(nullValue()));
    }

    /** Lays out a repository in the folder it is given. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Init {
        static void main(String[] args) throws IOException, InterruptedException {
            new GitFixtures("Fixture Author").init(Path.of(args[0]));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0012")
    void aGitDirectoryOfTheCallerIsNotUsed() throws Exception {
        Path inner = Files.createDirectory(work.resolve("inner"));
        Path outer = work.resolve("outer.git");

        ChildJvm.Result result = ChildJvm.running(Init.class).arguments(inner.toString()).environment("GIT_DIR", outer.toString())
                .environment("GIT_WORK_TREE", work.toString()).run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(Files.isDirectory(inner.resolve(".git")));
        assertFalse(Files.exists(outer), "the repository named by the caller is untouched");
    }

    @Test
    @VeridgerCase("CF-TC-INT-0013")
    void aMachineWithoutGitFailsTheTest() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Init.class).arguments(work.toString()).environment("PATH", work.toString()).run();

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("AssertionError") && result.output().contains("no git program"), result.output());
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    private String lastCommitIdentity() throws IOException, InterruptedException {
        List<String> command = List.of("git", "-C", work.toString(), "log", "-1", "--format=%an|%ae|%cn");
        Path output = work.resolve("said.txt");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        assertTrue(process.waitFor(1, TimeUnit.MINUTES));
        assertEquals(0, process.exitValue());
        return Files.readString(output, StandardCharsets.UTF_8).strip();
    }
}
