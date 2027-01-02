// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link ToolProcess#start}: the live standard-I/O session. */
@VeridgerKind("INT")
class ToolProcessErrorPathsTest {
    private static final Duration LONG = Duration.ofMinutes(2);
    private static final Duration GRACE = Duration.ofSeconds(10);
    private static final Duration WAIT = Duration.ofSeconds(10);

    @TempDir
    Path temporary;

    private static List<String> probe(String... arguments) {
        return ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments(arguments).command();
    }

    private ToolProcess.Command session(List<String> command) {
        return ToolProcess.Command.of(command, LONG, GRACE, WAIT).inDirectory(temporary);
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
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
    @VeridgerCase("CF-TC-INT-0122")
    void aStdioPeerHasOnlyTheEnvironmentItIsGiven() throws Exception {
        var command = session(probe("env", inheritedVariable())).withEnvironment(ToolProcess.Environment.empty().setting(loaderVariables()));
        try (ToolProcess.Stdio stdio = ToolProcess.start(command)) {
            assertEquals("<unset>", new String(stdio.output().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(0, stdio.waitFor());
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0123")
    void startRejectsWhatASessionCannotHave() {
        var command = session(List.of("cmd"));
        assertThrows(NullPointerException.class, () -> {
            try (ToolProcess.Stdio stdio = ToolProcess.start(nullValue())) {
                fail("expected NullPointerException, got " + stdio);
            }
        });
        for (ToolProcess.Command other : List.of(command.withStdin(ToolProcess.Stdin.bytes(new byte[0])),
                command.withOutput(ToolProcess.Capture.bytes(1, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard()),
                command.withOutput(ToolProcess.Capture.discard(), ToolProcess.Capture.bytes(1, ToolProcess.Overflow.FAIL)))) {
            assertThrows(IllegalArgumentException.class, () -> {
                try (ToolProcess.Stdio stdio = ToolProcess.start(other)) {
                    fail("expected IllegalArgumentException, got " + stdio);
                }
            });
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0124")
    void aStdioPeerThatCannotStartIsAnIoException() {
        var missing = session(List.of(temporary.resolve("missing-program").toString()));
        // Closed at once if it started after all, so a failing check leaves no process behind.
        assertThrows(IOException.class, () -> ToolProcess.start(missing).close());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0125")
    void aSessionExchangesStreamsWaitsForExitAndEndsARunningProcessOnClose() throws Exception {
        try (ToolProcess.Stdio stdio = ToolProcess.start(session(probe("echo-input")))) {
            byte[] payload = "stdio-roundtrip".getBytes(StandardCharsets.UTF_8);
            stdio.input().write(payload);
            stdio.input().close();
            byte[] reply = stdio.output().readAllBytes();
            assertEquals(0, stdio.waitFor());
            assertFalse(stdio.isAlive());
            assertEquals("stdio-roundtrip", new String(reply, StandardCharsets.UTF_8));
        }

        Path pidFile = temporary.resolve("stdio-sleep.pid");
        var sleeping = ToolProcess.Command.of(probe("sleep", pidFile.toString()), LONG, Duration.ZERO, WAIT).inDirectory(temporary);
        ToolProcess.Stdio sleeper = ToolProcess.start(sleeping);
        try (sleeper) {
            assertTrue(sleeper.isAlive());
            assertTrue(Long.parseLong(Awaiting.textOf(pidFile, LONG)) > 0, "child JVM should write its pid file");
        }
        // Idempotent close
        sleeper.close();
        assertFalse(sleeper.isAlive());
        long pid = Long.parseLong(Files.readString(pidFile).trim());
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0026")
    void closingTheSessionClosesTheInputAndLetsThePeerEndByItself() throws Exception {
        ToolProcess.Stdio stdio = ToolProcess.start(ToolProcess.Command.of(probe("echo-input"), LONG, LONG, WAIT).inDirectory(temporary));
        try (stdio) {
            assertEquals(List.of(), stdio.end());
            assertEquals(0, stdio.waitFor());
        }
    }

    /** A peer that ended by itself holds its streams until they are closed. */
    @Test
    @VeridgerCase("CF-TC-INT-0126")
    void closingAStdioPeerThatHasEndedClosesItsStreams() throws Exception {
        ToolProcess.Stdio ended = ToolProcess.start(session(probe("say", "0")));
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
}
