// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * The one place a test runs the {@code git} program to lay out a repository, so that what it makes does not depend on the machine's own git settings and a stuck git does not hold
 * the test forever.
 *
 * <p>The user's and the system's configuration are kept out: {@code GIT_CONFIG_GLOBAL} is {@code /dev/null}, the value git documents for reading no
 * such file (git itself reads the name, on Windows too), {@code GIT_CONFIG_NOSYSTEM} leaves the system file unread; the author, signing, the first branch's name and
 * line endings are given on the command, the author's name by the one who makes this object. No {@code GIT_*} variable of the caller reaches git: {@code GIT_DIR}, {@code GIT_WORK_TREE}
 * and {@code GIT_INDEX_FILE}, which a git hook sets, would make the commands work on that repository instead of the given folder. Messages are in English ({@code LC_ALL=C}); the output is
 * read as UTF-8, git's own encoding of paths and messages. A machine without git fails the test.
 */
public final class GitFixtures {
    private static final long GIT_SECONDS = 60;

    private final String authorName;

    /**
     * Creates a fixture runner using {@code authorName} for all commits and tags it creates.
     *
     * @param authorName the author and committer name of the commits and tags these calls make
     */
    public GitFixtures(String authorName) {
        this.authorName = Objects.requireNonNull(authorName, "authorName");
    }

    /**
     * Runs {@code git -C folder arguments...}; fails the test, with git's output, when git ends with an error or runs past the deadline.
     *
     * @param folder repository working directory passed to {@code git -C}
     * @param arguments git subcommand and arguments
     * @throws IOException if creating the output capture file or starting git fails
     * @throws InterruptedException if interrupted while waiting for git to finish
     */
    public void git(Path folder, String... arguments) throws IOException, InterruptedException {
        Path printed = Files.createTempFile("git-", ".out");
        Throwable primaryFailure = null;
        Process process = null;
        try {
            List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=" + authorName, "-c", "user.email=test@example.invalid", "-c", "commit.gpgsign=false",
                    "-c", "tag.gpgsign=false", "-c", "init.defaultBranch=main", "-c", "core.autocrlf=false", "-C", folder.toString()));
            command.addAll(List.of(arguments));
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(printed.toFile());
            builder.environment().keySet().removeIf(name -> name.toUpperCase(Locale.ROOT).startsWith("GIT_"));
            ChildEnvironment.put(builder.environment(), "GIT_CONFIG_GLOBAL", "/dev/null");
            ChildEnvironment.put(builder.environment(), "GIT_CONFIG_NOSYSTEM", "1");
            ChildEnvironment.put(builder.environment(), "LC_ALL", "C");
            try {
                process = builder.start();
            } catch (IOException noGit) {
                throw new AssertionError("this machine has no git program to lay out a repository: " + noGit.getMessage(), noGit);
            }
            process.getOutputStream().close();
            if (!process.waitFor(GIT_SECONDS, TimeUnit.SECONDS)) {
                terminate(process);
                throw new AssertionError("git did not end in " + GIT_SECONDS + " seconds: " + command);
            }
            if (process.exitValue() != 0) {
                throw new AssertionError("git exited " + process.exitValue() + ": " + command + "\n" + new String(Files.readAllBytes(printed), StandardCharsets.UTF_8));
            }
        } catch (Throwable failure) {
            primaryFailure = failure;
            if (process != null && process.isAlive()) {
                terminate(process);
            }
            throw failure;
        } finally {
            try {
                Files.deleteIfExists(printed);
            } catch (IOException cleanupFailure) {
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(cleanupFailure);
                } else {
                    throw cleanupFailure;
                }
            }
        }
    }

    private static void terminate(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    process.waitFor(10, TimeUnit.SECONDS);
                    break;
                } catch (InterruptedException _) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Makes {@code folder} a repository.
     *
     * @param folder directory to initialize with {@code git init -q}
     * @throws IOException if creating the output capture file or starting git fails
     * @throws InterruptedException if interrupted while waiting for git to finish
     */
    public void init(Path folder) throws IOException, InterruptedException {
        git(folder, "init", "-q");
    }
}
