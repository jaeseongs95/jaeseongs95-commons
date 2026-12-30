// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Real processes, no substitutes: what ProcessWatch reports is what the JDK's ProcessHandle says, on every OS alike. */
@VeridgerKind("SEC")
class ProcessWatchTest {
    private static final Duration WAIT = Duration.ofSeconds(20);
    private Process process;

    @AfterEach
    void stop() {
        if (process != null) {
            process.destroyForcibly();
        }
    }

    private static long now() {
        return Instant.now().toEpochMilli();
    }

    /**
     * The watch wakes its caller from the exit future, which holds its result before it runs what depends on it: once the caller is woken the end is already the watch's
     * answer, with nothing to wait for.
     */
    @Test
    void reportsTheEndOfAWatchedProcessAndWakesTheCaller() throws Exception {
        process = HostProcessFixture.start();
        CountDownLatch woken = new CountDownLatch(1);
        try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, woken::countDown)) {
            assertFalse(watch.startToken().isBlank());
            assertEquals(Optional.empty(), watch.endReason());
            process.destroyForcibly();
            assertTrue(woken.await(WAIT.toSeconds(), TimeUnit.SECONDS));
            assertEquals(Optional.of(ProcessWatch.EndReason.PROCESS_ENDED), watch.endReason());
            assertEquals(Optional.of(ProcessWatch.EndReason.PROCESS_ENDED), watch.endReason(), "the end stays the answer");
        }
    }

    /** A process this JVM has waited for has ended: no process holds its id until the system gives the id to another. */
    @Test
    void refusesAPidNothingUses() throws Exception {
        process = HostProcessFixture.start();
        long pid = process.pid();
        process.destroyForcibly();
        process.waitFor();
        assertEquals(Optional.empty(), ProcessHandle.of(pid), "a process that was waited for is gone");
        ProcessWatch.BindFailed failed = assertThrows(ProcessWatch.BindFailed.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(pid, now(), () -> { })) {
                fail("bind must fail for an exited pid, got " + watch.startToken());
            }
        });
        assertEquals(ProcessWatch.BindFailed.Reason.PROCESS_GONE, failed.reason());
    }

    @Test
    void refusesAProcessBornAfterTheReportedTime() throws Exception {
        long before = now() - 30_000;
        process = HostProcessFixture.start();
        ProcessWatch.BindFailed failed = assertThrows(ProcessWatch.BindFailed.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(process.pid(), before, () -> { })) {
                fail("bind must fail when process was born after aliveAt, got " + watch.startToken());
            }
        });
        assertEquals(ProcessWatch.BindFailed.Reason.BORN_AFTER_BOUND, failed.reason());
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0011")
    void handlesExtremeAliveAtBoundsAndNullOnExit() throws Exception {
        process = HostProcessFixture.start();
        assertThrows(NullPointerException.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now(), nullValue())) {
                fail("bind must reject null onExit, got " + watch.startToken());
            }
        });

        try (ProcessWatch watch = ProcessWatch.bind(process.pid(), Long.MAX_VALUE, () -> { })) {
            assertFalse(watch.startToken().isBlank());
        }

        ProcessWatch.BindFailed failed = assertThrows(ProcessWatch.BindFailed.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(process.pid(), Long.MIN_VALUE, () -> { })) {
                fail("bind must fail for Long.MIN_VALUE aliveAt, got " + watch.startToken());
            }
        });
        assertEquals(ProcessWatch.BindFailed.Reason.BORN_AFTER_BOUND, failed.reason());
    }

    /** The same intent as the earlier read of the OS's own start field: the token that identifies a birth is what the JDK reports as the process's start time. */
    @Test
    void theStartTokenIsTheJdksStartInstantOfTheBoundProcess() throws Exception {
        process = HostProcessFixture.start();
        try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, () -> { });
                ProcessWatch second = ProcessWatch.bind(process.pid(), now() + 60_000, () -> { })) {
            assertEquals(ProcessHandle.of(process.pid()).orElseThrow().info().startInstant().orElseThrow().toString(), watch.startToken());
            assertEquals(watch.startToken(), second.startToken(), "two binds of one process read one birth");
        }
    }

    /** Closing a watch gives up the notification; it is not an end of the process even after the process exits. */
    @Test
    void closingAWatchOfALiveHostReportsNoEnd() throws Exception {
        process = HostProcessFixture.start();
        AtomicBoolean called = new AtomicBoolean();
        ProcessWatch watch;
        try (ProcessWatch active = ProcessWatch.bind(process.pid(), now() + 60_000, () -> called.set(true))) {
            watch = active;
        }
        watch.close();
        process.destroyForcibly();
        process.waitFor();
        assertFalse(called.get(), "onExit must not run after close()");
        assertEquals(Optional.empty(), watch.endReason());
    }

    /** Closing a watch after the process has already exited also returns empty per Javadoc contract. */
    @Test
    void closingAWatchAfterProcessExitReturnsEmptyEndReason() throws Exception {
        process = HostProcessFixture.start();
        CountDownLatch woken = new CountDownLatch(1);
        ProcessWatch watch;
        try (ProcessWatch active = ProcessWatch.bind(process.pid(), now() + 60_000, woken::countDown)) {
            watch = active;
            process.destroyForcibly();
            assertTrue(woken.await(WAIT.toSeconds(), TimeUnit.SECONDS));
            assertEquals(Optional.of(ProcessWatch.EndReason.PROCESS_ENDED), active.endReason());
        }
        assertEquals(Optional.empty(), watch.endReason(), "endReason() must be empty after close() even if the process already exited");
    }
}
