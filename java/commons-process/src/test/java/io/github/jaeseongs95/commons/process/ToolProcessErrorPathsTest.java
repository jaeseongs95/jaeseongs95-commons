// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;

class ToolProcessErrorPathsTest {
    private static final Duration LONG = Duration.ofMinutes(2);
    private static final Duration KILL_GRACE = Duration.ofSeconds(10);

    @TempDir
    Path temporary;

    private Path scratchHome;

    @BeforeEach
    void prepareScratchHome() throws IOException {
        scratchHome = ScratchHomes.ownerOnly(temporary);
    }

    private static List<String> probe(String... arguments) {
        return ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments(arguments).command();
    }

    private static ToolProcess.Outcome run(ToolProcess.Request request, Path home) throws IOException, InterruptedException {
        return ToolProcess.run(request, home, ScratchHomes.PREFIX, KILL_GRACE);
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void requestConstructorRejectsInvalidCommandTimeoutAndOutputLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> ToolProcess.Request.of(List.of(), ToolProcess.Stderr.DISCARD, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, Duration.ofSeconds(1)).limitedTo(-1));
        assertThrows(NullPointerException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), nullValue(), Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, nullValue()));
        Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "v");
        assertThrows(NullPointerException.class,
                () -> ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, Duration.ofSeconds(1)).withEnvironment(nullKey));
        assertThrows(IllegalArgumentException.class,
                () -> ToolProcess.run(ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, LONG), scratchHome, ScratchHomes.PREFIX, Duration.ofMillis(-1)));
        assertThrows(NullPointerException.class,
                () -> ToolProcess.run(ToolProcess.Request.of(List.of("cmd"), ToolProcess.Stderr.DISCARD, LONG), scratchHome, ScratchHomes.PREFIX, nullValue()));
    }

    @Test
    void launchFailureReportsStartedFalse() {
        ToolProcess.Request missing = ToolProcess.Request.of(List.of(temporary.resolve("missing-executable").toString()), ToolProcess.Stderr.DISCARD, LONG);
        ToolProcess.RunFailure failure = assertThrows(ToolProcess.RunFailure.class, () -> run(missing, scratchHome));
        assertFalse(failure.started());
    }

    /** A variable of this process that neither the JVM nor the OS loader needs. */
    private static String inheritedVariable() {
        return System.getenv().keySet().stream()
                .filter(key -> key.matches("[A-Za-z_][A-Za-z0-9_]*") && !ChildJvm.LOADER_VARIABLES.contains(key.toLowerCase(Locale.ROOT)))
                .findFirst().orElseThrow();
    }

    private static Map<String, String> loaderVariables() {
        Map<String, String> needed = new HashMap<>(System.getenv());
        needed.keySet().removeIf(key -> !ChildJvm.LOADER_VARIABLES.contains(key.toLowerCase(Locale.ROOT)));
        return needed;
    }

    @Test
    void withoutInheritedEnvironmentClearsParentVariables() throws Exception {
        ToolProcess.Request request = ToolProcess.Request.of(probe("env", inheritedVariable()), ToolProcess.Stderr.DISCARD, LONG)
                .withoutInheritedEnvironment()
                .withEnvironment(loaderVariables());
        ToolProcess.Finished done = assertInstanceOf(ToolProcess.Finished.class, run(request, scratchHome));
        assertEquals(0, done.exitCode());
        byte[] output = done.output();
        assertNotNull(output);
        assertEquals("<unset>", new String(output, StandardCharsets.UTF_8));
    }

    @Test
    void aStdioPeerHasOnlyTheEnvironmentItIsGiven() throws Exception {
        try (ToolProcess.Stdio stdio = ToolProcess.startStdio(probe("env", inheritedVariable()), temporary, loaderVariables(), KILL_GRACE)) {
            assertEquals("<unset>", new String(stdio.output().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(0, stdio.waitFor());
        }
    }

    @Test
    void startStdioRejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(List.of(), temporary, Map.of(), KILL_GRACE)) {
                fail("expected IllegalArgumentException, got " + stdio);
            }
        });
        assertThrows(NullPointerException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(nullValue(), temporary, Map.of(), KILL_GRACE)) {
                fail("expected NullPointerException, got " + stdio);
            }
        });
        assertThrows(NullPointerException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(List.of("cmd"), nullValue(), Map.of(), KILL_GRACE)) {
                fail("expected NullPointerException, got " + stdio);
            }
        });
        assertThrows(NullPointerException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(List.of("cmd"), temporary, nullValue(), KILL_GRACE)) {
                fail("expected NullPointerException, got " + stdio);
            }
        });
        assertThrows(NullPointerException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(List.of("cmd"), temporary, Map.of(), nullValue())) {
                fail("expected NullPointerException, got " + stdio);
            }
        });
        assertThrows(IllegalArgumentException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.startStdio(List.of("cmd"), temporary, Map.of(), Duration.ofMillis(-1))) {
                fail("expected IllegalArgumentException, got " + stdio);
            }
        });
    }

    @Test
    void aStdioPeerThatCannotStartIsAnIoException() {
        List<String> missing = List.of(temporary.resolve("missing-program").toString());
        // Closed at once if it started after all, so a failing check leaves no process behind.
        assertThrows(IOException.class, () -> ToolProcess.startStdio(missing, temporary, Map.of(), KILL_GRACE).close());
    }

    @Test
    void startStdioExchangesStreamsWaitsForExitAndKillsRunningProcessOnClose() throws Exception {
        Map<String, String> environment = Map.copyOf(System.getenv());
        try (ToolProcess.Stdio stdio = ToolProcess.startStdio(probe("echo-input"), temporary, environment, KILL_GRACE)) {
            byte[] payload = "stdio-roundtrip".getBytes(StandardCharsets.UTF_8);
            stdio.input().write(payload);
            stdio.input().close();
            byte[] reply = stdio.output().readAllBytes();
            assertEquals(0, stdio.waitFor());
            assertFalse(stdio.isAlive());
            assertEquals("stdio-roundtrip", new String(reply, StandardCharsets.UTF_8));
        }

        Path pidFile = temporary.resolve("stdio-sleep.pid");
        ToolProcess.Stdio sleeper = ToolProcess.startStdio(probe("sleep", pidFile.toString()), temporary, environment, KILL_GRACE);
        try (sleeper) {
            assertTrue(sleeper.isAlive());
            assertTrue(waitForPid(pidFile) > 0, "child JVM should write its pid file");
        }
        // Idempotent close
        sleeper.close();
        assertFalse(sleeper.isAlive());
        long pid = Long.parseLong(Files.readString(pidFile).trim());
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    /** A peer that ended by itself holds its streams until they are closed. */
    @Test
    void closingAStdioPeerThatHasEndedClosesItsStreams() throws Exception {
        ToolProcess.Stdio ended = ToolProcess.startStdio(probe("say", "0"), temporary, System.getenv(), KILL_GRACE);
        try (ended) {
            ended.output().readAllBytes();
            ended.waitFor();
        }
        Awaiting.answer(() -> {
            try {
                assertEquals(-1, ended.output().read());
                return Optional.empty();
            } catch (IOException closed) {
                return Optional.of(closed);
            }
        }, Duration.ofSeconds(10), "the output to be closed");
    }

    private static long waitForPid(Path pidFile) throws InterruptedException {
        return Long.parseLong(Awaiting.textOf(pidFile, Duration.ofSeconds(10)));
    }

    @Test
    void aHomeThatIsAFolderIsUsedAndOneThatIsNotIsRefusedWithoutAnyOtherHomeTried() throws Exception {
        ToolProcess.Request say = ToolProcess.Request.of(probe("say", "0"), ToolProcess.Stderr.DISCARD, LONG);
        ToolProcess.Finished ok = assertInstanceOf(ToolProcess.Finished.class, run(say, scratchHome));
        assertEquals(0, ok.exitCode());

        Path notADir = Files.writeString(temporary.resolve("plain-file"), "x");
        ToolProcess.RunFailure refused = assertThrows(ToolProcess.RunFailure.class, () -> run(say, notADir));
        assertFalse(refused.started());
        assertNotNull(refused.getCause());
        assertTrue(refused.getCause().getMessage().contains("not a directory"), refused.getCause().getMessage());
    }

    /** The tool has started another process, as a launcher starts a server: both end with the caller's interrupt. */
    @Test
    void interruptingTheWaitingCallerKillsTheToolAndWhatItStartedAndPropagatesTheInterrupt() throws Exception {
        Path toolPid = temporary.resolve("tool.pid");
        Path startedPid = temporary.resolve("started.pid");
        ToolProcess.Request tree = ToolProcess.Request.of(probe("tree", toolPid.toString(), startedPid.toString()), ToolProcess.Stderr.DISCARD, LONG);
        FutureTask<ToolProcess.Outcome> run = new FutureTask<>(() -> run(tree, scratchHome));
        Thread runner = new Thread(run);
        runner.start();
        List<ProcessHandle> processes = new ArrayList<>();
        for (Path file : List.of(toolPid, startedPid)) {
            processes.add(ProcessHandle.of(Long.parseLong(Awaiting.textOf(file, LONG))).orElseThrow());
        }
        runner.interrupt();
        assertInstanceOf(InterruptedException.class, assertThrows(ExecutionException.class, () -> run.get(30, TimeUnit.SECONDS)).getCause());
        for (ProcessHandle process : processes) {
            process.onExit().get(30, TimeUnit.SECONDS);
        }
    }
}
