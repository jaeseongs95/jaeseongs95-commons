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

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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
    @VeridgerCase("CF-TC-SEC-0281")
    void reportsTheEndOfAWatchedProcessAndWakesTheCaller() throws Exception {
        process = HostProcessFixture.start();
        CountDownLatch woken = new CountDownLatch(1);
        try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, woken::countDown)) {
            assertFalse(watch.startToken().isBlank());
            assertFalse(watch.hasEnded());
            process.destroyForcibly();
            assertTrue(woken.await(WAIT.toSeconds(), TimeUnit.SECONDS));
            assertTrue(watch.hasEnded());
            assertTrue(watch.hasEnded(), "the end stays the answer");
        }
    }

    /** A process this JVM has waited for has ended: no process holds its id until the system gives the id to another. */
    @Test
    @VeridgerCase("CF-TC-SEC-0282")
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
    @VeridgerCase("CF-TC-SEC-0283")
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
    @VeridgerCase("CF-TC-SEC-0284")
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
    @VeridgerCase("CF-TC-SEC-0285")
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
        assertFalse(watch.hasEnded());
    }

    /** Closing a watch after the process has already exited also returns false per Javadoc contract. */
    @Test
    @VeridgerCase("CF-TC-SEC-0286")
    void closingAWatchAfterProcessExitReportsNotEnded() throws Exception {
        process = HostProcessFixture.start();
        CountDownLatch woken = new CountDownLatch(1);
        ProcessWatch watch;
        try (ProcessWatch active = ProcessWatch.bind(process.pid(), now() + 60_000, woken::countDown)) {
            watch = active;
            process.destroyForcibly();
            assertTrue(woken.await(WAIT.toSeconds(), TimeUnit.SECONDS));
            assertTrue(active.hasEnded());
        }
        assertFalse(watch.hasEnded(), "hasEnded() must be false after close() even if the process already exited");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0287")
    void rejectsSelfPidAndSupportsCustomStartTolerance() throws Exception {
        long selfPid = ProcessHandle.current().pid();
        assertThrows(IllegalArgumentException.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(selfPid, now() + 60_000, () -> { })) {
                fail("bind must reject current process pid, got " + watch.startToken());
            }
        });

        process = HostProcessFixture.start();
        assertThrows(NullPointerException.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, nullValue(), () -> { })) {
                fail("bind must reject null tolerance, got " + watch.startToken());
            }
        });
        assertThrows(IllegalArgumentException.class, () -> {
            try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, Duration.ofMillis(-1), () -> { })) {
                fail("bind must reject negative tolerance, got " + watch.startToken());
            }
        });

        try (ProcessWatch watch = ProcessWatch.bind(process.pid(), now() + 60_000, Duration.ofSeconds(5), () -> { })) {
            String plus4s = Instant.parse(watch.startToken()).plusSeconds(4).toString();
            String plus6s = Instant.parse(watch.startToken()).plusSeconds(6).toString();
            assertTrue(watch.sameBirth(plus4s));
            assertFalse(watch.sameBirth(plus6s));
        }
    }
}
