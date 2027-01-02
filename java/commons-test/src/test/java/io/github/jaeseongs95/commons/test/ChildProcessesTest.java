// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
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

    /** Starts {@link TracksItsParent} below itself and ends with its exit code. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Middle {
        static void main() throws IOException, InterruptedException {
            Process leaf = ChildJvm.running(TracksItsParent.class).start();
            leaf.getInputStream().transferTo(System.out);
            System.exit(leaf.waitFor());
        }
    }

    /** Tracks the process that started it and closes: 0 when the close names that process and leaves it. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class TracksItsParent {
        static void main() {
            ProcessHandle parent = ProcessHandle.current().parent().orElseThrow();
            ChildProcesses children = new ChildProcesses(Duration.ofMinutes(1));
            children.track(parent);
            try {
                children.close();
                System.exit(2);
            } catch (AssertionError named) {
                System.exit(named.getMessage().contains("pid " + parent.pid() + " ") ? 0 : 3);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0207")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0208")
    void aProcessThatStillRunsIsNamed() {
        AssertionError failure = assertThrows(AssertionError.class, () -> {
            try (ChildProcesses children = new ChildProcesses(Duration.ofMillis(100))) {
                children.track(new FakeHandle(Long.MAX_VALUE - 1000, Behaviour.STAYS));
            }
        });

        assertTrue(failure.getMessage().contains("pid " + (Long.MAX_VALUE - 1000) + " the-program"), failure.getMessage());
        assertTrue(failure.getMessage().contains("command line: the-program --flag"), failure.getMessage());
    }

    // TODO-CASE A tree of which each ended process turns out to have started another is given up, and a process still there is named.
    @Test
    void aTreeThatNeverStopsStartingProcessesFailsAndNamesOne() {
        AssertionError failure = assertThrows(AssertionError.class, () -> {
            try (ChildProcesses children = new ChildProcesses(LONG)) {
                children.track(new FakeHandle(Long.MAX_VALUE - 1000, Behaviour.STARTS_ANOTHER));
            }
        });

        // one process is found in each of the hundred rounds after which the tree is given up
        assertTrue(failure.getMessage().contains("pid " + (Long.MAX_VALUE - 1100) + " the-program"), failure.getMessage());
        assertTrue(failure.getMessage().contains("command line: the-program --flag"), failure.getMessage());
    }

    // TODO-CASE Every process that is tracked, not only the first, is waited for through its own Process.
    @Test
    void everyTrackedProcessIsWaitedForThroughItsOwnProcess() {
        RecordingProcess first = new RecordingProcess(Long.MAX_VALUE - 2000);
        RecordingProcess second = new RecordingProcess(Long.MAX_VALUE - 3000);

        try (ChildProcesses children = new ChildProcesses(LONG)) {
            children.track(first);
            children.track(second);
        }

        assertTrue(first.awaited, "the first process");
        assertTrue(second.awaited, "the second process");
    }

    // TODO-CASE A tracked ancestor of the running JVM is not ended and is named as still running.
    @Test
    void anAncestorThatIsTrackedIsNamedAndNotEnded() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Middle.class).run();

        assertEquals(0, result.exitCode(), result.output());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0209")
    void releaseEndsTheProcessesAndDeletes() throws Exception {
        Path folder = Files.createDirectory(work.resolve("held"));
        Files.writeString(folder.resolve("file"), "x");
        try (ChildProcesses children = new ChildProcesses(LONG)) {
            Process child = children.start(new ProcessBuilder(ChildJvm.running(WaitingJvm.class).argumentFileIn(work).command()).directory(folder.toFile()));

            Path other = Files.createDirectory(work.resolve("held-too"));
            Process second = children.start(new ProcessBuilder(ChildJvm.running(WaitingJvm.class).argumentFileIn(work).command()).directory(other.toFile()));

            children.release(folder, other);

            assertFalse(child.isAlive());
            assertFalse(second.isAlive());
            assertFalse(Files.exists(folder));
            assertFalse(Files.exists(other));
        }
    }

    /** How a {@link FakeHandle} behaves. */
    private enum Behaviour {
        /** Never ends. */
        STAYS,
        /** Has ended, and each listing of it finds another that it started. */
        STARTS_ANOTHER,
        /** Has ended and started nothing. */
        ENDED
    }

    /** A process without a real process of the host. */
    private record FakeHandle(long pid, Behaviour behaviour) implements ProcessHandle {
        @Override
        public Stream<ProcessHandle> descendants() {
            return behaviour == Behaviour.STARTS_ANOTHER ? Stream.of(new FakeHandle(pid - 1, behaviour)) : Stream.empty();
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
            return behaviour == Behaviour.STAYS ? new CompletableFuture<>() : CompletableFuture.completedFuture(this);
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
            return behaviour == Behaviour.STAYS;
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Long.compare(pid, other.pid());
        }
    }

    /** A process of which only the waits are of interest. */
    private static final class RecordingProcess extends Process {
        private final long id;
        private boolean awaited;

        RecordingProcess(long id) {
            this.id = id;
        }

        @Override
        public ProcessHandle toHandle() {
            return new FakeHandle(id, Behaviour.ENDED);
        }

        @Override
        public boolean waitFor(long time, TimeUnit unit) {
            awaited = true;
            return true;
        }

        @Override
        public int waitFor() {
            awaited = true;
            return 0;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public void destroy() {
            // it has ended
        }

        @Override
        public Process destroyForcibly() {
            return this;
        }

        @Override
        public boolean isAlive() {
            return false;
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }
    }
}
