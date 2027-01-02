// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("INT")
public class ToolProcessGapTest {
    private static final Duration LONG = Duration.ofMinutes(1);

    @TempDir
    Path temporary;

    @Test
    @VeridgerCase("CF-TC-INT-0127")
    void stdioCloseWhileInterruptedKillsProcessAndPreservesInterruptFlag() throws Exception {
        Path pidFile = temporary.resolve("stdio-interrupt.pid");
        ToolProcess.Stdio stdio = ToolProcess.start(ToolProcess.Command
                .of(ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments("sleep", pidFile.toString()).command(), LONG, Duration.ofSeconds(10), Duration.ofSeconds(10))
                .inDirectory(temporary));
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
}
