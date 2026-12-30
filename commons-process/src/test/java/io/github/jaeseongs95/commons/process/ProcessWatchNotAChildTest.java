// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A watched host is no child of the watcher: it was started by the user's shell or desktop. The JDK learns of the end of such a process by asking for it, not by
 * collecting it, and a watcher that started again reads its start in another JVM than the one that stored it. These cases watch a sleeper that another JVM started and collects.
 */
class ProcessWatchNotAChildTest {
    private static final Duration WAIT = Duration.ofSeconds(30);
    private Process parent;
    private long sleeper = -1;

    @AfterEach
    void stop() {
        if (sleeper > 0) {
            ProcessHandle.of(sleeper).ifPresent(ProcessHandle::destroyForcibly);
        }
        if (parent != null) {
            parent.destroyForcibly();
        }
    }

    @Test
    void theEndOfAProcessThatIsNoChildOfTheServerIsSeenAndTheStartAnotherJvmReadIsTheSameBirth() throws Exception {
        parent = HostProcessFixture.startParent();
        FutureTask<String> firstLine = new FutureTask<>(() -> {
            try (BufferedReader reader = parent.inputReader(StandardCharsets.UTF_8)) {
                return reader.readLine();
            }
        });
        Thread.ofVirtual().start(firstLine);
        String line = firstLine.get(WAIT.toSeconds(), TimeUnit.SECONDS);
        String[] fields = line.split(" ", 2);
        sleeper = Long.parseLong(fields[0]);
        String storedByAnotherJvm = fields[1];
        ProcessHandle handle = ProcessHandle.of(sleeper).orElseThrow();
        assertFalse(ProcessHandle.current().children().anyMatch(child -> child.pid() == handle.pid()), "the sleeper is no child of this JVM");

        CountDownLatch woken = new CountDownLatch(1);
        try (ProcessWatch watch = ProcessWatch.bind(sleeper, Instant.now().toEpochMilli() + 60_000, woken::countDown)) {
            // the start this JVM reads and the start the other JVM read are one birth, as a restored session asks
            assertTrue(watch.sameBirth(storedByAnotherJvm), watch.startToken() + " and " + storedByAnotherJvm);
            assertEquals(Optional.empty(), watch.endReason());

            handle.destroyForcibly();
            assertTrue(woken.await(WAIT.toSeconds(), TimeUnit.SECONDS), "the end of a process that is no child is seen");
            assertEquals(Optional.of(ProcessWatch.EndReason.PROCESS_ENDED), watch.endReason());
        }
    }
}
