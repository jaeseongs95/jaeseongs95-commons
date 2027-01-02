// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a test started is ended with what it started, and what cannot be ended fails the test and is named. */
@Timeout(180)
@VeridgerKind("UNIT")
class ChildProcessesTest {
    private static final Duration LONG = Duration.ofMinutes(1);

    @TempDir
    Path work;

    /** Starts a child of its own, which writes its id to the file it is given, and stays. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Parent {
        static void main(String[] args) throws IOException, InterruptedException {
            // Not a program that ends when the pipe of its parent closes: only ending it ends it.
            Process child = ChildJvm.running(ChildJvmTest.Staying.class).arguments(args[0]).start();
            child.waitFor();
        }
    }

    // TODO-CASE Closing ends a started process and the process it started.
    @Test
    void closingEndsTheProcessAndWhatItStarted() throws Exception {
        Path pidFile = work.resolve("pid");
        Process parent;
        ProcessHandle grandchild;
        try (ChildProcesses children = new ChildProcesses(LONG)) {
            parent = children.start(new ProcessBuilder(ChildJvm.running(Parent.class).argumentFileIn(work).arguments(pidFile.toString()).command())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD));
            grandchild = ProcessHandle.of(Long.parseLong(Awaiting.textOf(pidFile, LONG))).orElseThrow();
        }

        assertFalse(parent.isAlive());
        assertTrue(Awaiting.within(() -> !grandchild.isAlive(), LONG), "the grandchild is ended");
    }

    // TODO-CASE A process that cannot be ended fails the test with its id, program and command line.
    @Test
    void aProcessThatStillRunsIsNamed() {
        ChildProcesses children = new ChildProcesses(Duration.ofMillis(100));
        children.track(new Endless(Long.MAX_VALUE - 1000));

        AssertionError failure = assertThrows(AssertionError.class, children::close);

        assertTrue(failure.getMessage().contains("pid " + (Long.MAX_VALUE - 1000) + " the-program"), failure.getMessage());
        assertTrue(failure.getMessage().contains("command line: the-program --flag"), failure.getMessage());
    }

    // TODO-CASE release ends the processes and then deletes a folder with what is in it.
    @Test
    void releaseEndsTheProcessesAndDeletes() throws Exception {
        Path folder = Files.createDirectory(work.resolve("held"));
        Files.writeString(folder.resolve("file"), "x");
        ChildProcesses children = new ChildProcesses(LONG);
        Process child = children.start(new ProcessBuilder(ChildJvm.running(WaitingJvm.class).argumentFileIn(work).command()).directory(folder.toFile()));

        children.release(folder);

        assertFalse(child.isAlive());
        assertFalse(Files.exists(folder));
    }

    /** A process that never ends, without a real process of the host. */
    private record Endless(long pid) implements ProcessHandle {
        @Override
        public Stream<ProcessHandle> descendants() {
            return Stream.empty();
        }

        @Override
        public Stream<ProcessHandle> children() {
            return Stream.empty();
        }

        @Override
        public Optional<ProcessHandle> parent() {
            return Optional.empty();
        }

        @Override
        public ProcessHandle.Info info() {
            return new ProcessHandle.Info() {
                @Override
                public Optional<String> command() {
                    return Optional.of("the-program");
                }

                @Override
                public Optional<String> commandLine() {
                    return Optional.of("the-program --flag");
                }

                @Override
                public Optional<String[]> arguments() {
                    return Optional.empty();
                }

                @Override
                public Optional<Instant> startInstant() {
                    return Optional.of(Instant.EPOCH);
                }

                @Override
                public Optional<Duration> totalCpuDuration() {
                    return Optional.empty();
                }

                @Override
                public Optional<String> user() {
                    return Optional.empty();
                }
            };
        }

        @Override
        public CompletableFuture<ProcessHandle> onExit() {
            return new CompletableFuture<>();
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public boolean destroy() {
            return false;
        }

        @Override
        public boolean destroyForcibly() {
            return false;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Long.compare(pid, other.pid());
        }
    }
}
