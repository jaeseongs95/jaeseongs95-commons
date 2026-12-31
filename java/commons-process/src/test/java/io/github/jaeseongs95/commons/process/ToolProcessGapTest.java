// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;

public class ToolProcessGapTest {
    private static final Duration LONG = Duration.ofMinutes(1);

    @TempDir
    Path temporary;

    private Path scratchHome;

    @BeforeEach
    void prepareScratchHome() throws IOException {
        scratchHome = ScratchHomes.ownerOnly(temporary);
    }

    private static List<String> javaCommand(Class<?> mainClass, String... args) {
        return ChildJvm.running(mainClass, "commons.test").arguments(args).command();
    }

    /**
     * Child entry point that spawns an inherited-FD grandchild and exits immediately while the grandchild holds streams open. The grandchild holds them until the file
     * {@code args[2]} appears, then closes its standard streams (the handles it inherited) itself, writes {@code args[3]} and waits to be ended: the test learns that the
     * handles are released from the grandchild, not from the end of a process (on Windows a forcibly ended process holds its handles for a while after
     * {@link ProcessHandle#onExit()}, asked after the end, has completed).
     */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class InheritedDescendantProbe {
        static void main(String[] args) throws Exception {
            if ("child".equals(args[0])) {
                Process grandchild = new ProcessBuilder(javaCommand(InheritedDescendantProbe.class, "grandchild", args[2], args[3]))
                        .inheritIO()
                        .start();
                Files.writeString(Path.of(args[1]), Long.toString(grandchild.pid()));
                return;
            }
            if ("grandchild".equals(args[0])) {
                Path release = Path.of(args[1]);
                Awaiting.file(release, Duration.ofSeconds(60));
                // The standard descriptors themselves, which hold the handles the grandchild inherited (not the console streams wrapped around them). The run merges
                // the error stream into the output (Stderr.MERGE), so the error descriptor is the output's handle and is closed with it; a second close would fail.
                // Any handle left open would keep the test from deleting the scratch files below.
                new java.io.FileInputStream(java.io.FileDescriptor.in).close();
                new java.io.FileOutputStream(java.io.FileDescriptor.out).close();
                Files.writeString(Path.of(args[2]), "released");
                // Waits to be ended by the test.
                Thread.sleep(Duration.ofMinutes(1));
            }
        }
    }

    private static ToolProcess.Outcome run(ToolProcess.Request request, Path home) throws IOException, InterruptedException {
        return ToolProcess.run(request, home, ScratchHomes.PREFIX, Duration.ofSeconds(10));
    }

    @Test
    void stdioCloseWhileInterruptedKillsProcessAndPreservesInterruptFlag() throws Exception {
        Path pidFile = temporary.resolve("stdio-interrupt.pid");
        ToolProcess.Stdio stdio = ToolProcess.startStdio(javaCommand(ToolProcessProbe.class, "sleep", pidFile.toString()), temporary, System.getenv(), Duration.ofSeconds(10));
        ProcessHandle child = ProcessHandle.of(Long.parseLong(Awaiting.textOf(pidFile, LONG))).orElseThrow();
        try {
            boolean interruptKept;
            Thread.currentThread().interrupt();
            try {
                stdio.close();
            } finally {
                interruptKept = Thread.interrupted();
            }
            assertTrue(interruptKept, "kill must preserve the caller interrupt flag");
            // The child sleeps longer than this wait: its end within it is the kill's.
            child.onExit().get(30, TimeUnit.SECONDS);
            // On Windows that answer comes a few milliseconds before the system has closed what the child held, its working folder among it. The wait of the Process that started the
            // child ends after that, so the folder can be deleted when the test ends.
            stdio.waitFor();
        } finally {
            child.destroyForcibly();
        }
    }

    @Test
    void openHandlesHeldByGrandchildDefersCleanupWithoutThrowing() throws Exception {
        Path pidFile = temporary.resolve("grandchild.pid");
        Path release = temporary.resolve("grandchild.release");
        Path released = temporary.resolve("grandchild.released");
        ToolProcess.Request request = ToolProcess.Request.of(
                javaCommand(InheritedDescendantProbe.class, "child", pidFile.toString(), release.toString(), released.toString()),
                ToolProcess.Stderr.MERGE,
                LONG)
                .withInput("keep-open".getBytes(StandardCharsets.UTF_8));
        try {
            ToolProcess.Finished done = assertInstanceOf(ToolProcess.Finished.class, run(request, scratchHome));
            byte[] output = done.output();
            assertEquals(0, done.exitCode(), () -> new String(output, StandardCharsets.UTF_8));
            boolean posix = java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
            if (!posix) {
                // Windows does not delete a file another process holds open: the run left the scratch files the grandchild holds for later instead of failing.
                assertFalse(scratchEntries().isEmpty(), "the scratch files the grandchild holds are left, not deleted");
            } else {
                // POSIX deletes a name whatever holds the file open: the run removed its scratch files at once, the grandchild keeps only what it had opened.
                List<Path> left = scratchEntries();
                assertTrue(left.isEmpty(), "the scratch files are deleted though the grandchild holds them: " + left);
            }

            // The grandchild closes the handles it inherited; after that nothing holds the scratch files, and they can be deleted while it still runs.
            Files.writeString(release, "release");
            Awaiting.file(released, LONG);
            List<Path> entries = scratchEntries();
            for (int i = entries.size() - 1; i >= 0; i--) {
                Files.delete(entries.get(i));
            }
        } finally {
            if (Files.exists(pidFile)) {
                long pid = Long.parseLong(Files.readString(pidFile).trim());
                ProcessHandle.of(pid).ifPresent(handle -> {
                    // Asked before the end, onExit completes when the process has ended and released its handles, not only when its exit code is set.
                    java.util.concurrent.CompletableFuture<ProcessHandle> exit = handle.onExit();
                    handle.destroyForcibly();
                    exit.orTimeout(10, TimeUnit.SECONDS).join();
                });
            }
        }
    }

    /** What the runs left under the scratch home, parents before their entries. */
    private List<Path> scratchEntries() throws IOException {
        try (var walk = Files.walk(scratchHome)) {
            return walk.filter(entry -> !entry.equals(scratchHome)).sorted().toList();
        }
    }

    @Test
    void outputScratchFileFailureDiscardsCreatedScratchDirectory() throws IOException {
        Path backing = Files.createDirectory(temporary.resolve("scratch-fail-out"));
        VirtualScratch virtual = new VirtualScratch(backing, true, false);
        virtual.failToOpenSuffix = ".out";
        ToolProcess.Request request = ToolProcess.Request.of(
                javaCommand(ToolProcessProbe.class, "say", "0"),
                ToolProcess.Stderr.DISCARD,
                LONG);

        ToolProcess.RunFailure failure = assertThrows(ToolProcess.RunFailure.class, () -> run(request, virtual.virtualRoot()));
        assertFalse(failure.started());
        assertTrue(failure.getCause() != null && failure.getCause().getMessage().contains("simulated .out failure"),
                String.valueOf(failure.getCause()));
        try (var entries = Files.list(backing)) {
            assertEquals(0L, entries.count(), "scratch directory must be discarded after .out creation fails");
        }
    }
}
