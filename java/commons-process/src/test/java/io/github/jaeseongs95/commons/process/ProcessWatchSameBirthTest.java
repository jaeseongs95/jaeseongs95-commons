// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Whether a stored start token is the birth a watch bound. A program that restarts reads the start time of a process from another JVM, and the platform gives that time to a
 * precision of up to a second (and Linux adds it to a boot time the system clock can move), so the same process may be read a second apart; a process id taken by a later
 * process is later by more than that. The end of a process that is no child of the watcher is {@link ProcessWatchNotAChildTest}'s.
 */
@VeridgerKind("UNIT")
class ProcessWatchSameBirthTest {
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

    private static String shifted(String token, long millis) {
        return Instant.parse(token).plusMillis(millis).toString();
    }

    private ProcessWatch watchOfALiveProcess() throws IOException, ProcessWatch.BindFailed {
        process = HostProcessFixture.start();
        return ProcessWatch.bind(process.pid(), now() + 60_000, () -> { });
    }

    /** Two reads of one start time may differ by the clock's grain; the bind allows them two seconds, inclusive, and so does this. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0897")
    void aTokenWithinTwoSecondsIsTheSameBirthAndAnyOtherIsNot() throws Exception {
        try (ProcessWatch watch = watchOfALiveProcess()) {
            for (long millis : new long[] {0, 2_000, -2_000}) {
                assertTrue(watch.sameBirth(shifted(watch.startToken(), millis)), millis + " ms apart");
            }
            for (long millis : new long[] {2_001, -2_001}) {
                assertFalse(watch.sameBirth(shifted(watch.startToken(), millis)), millis + " ms apart");
            }
            String overMaxMillis = Instant.parse(watch.startToken()).plus(Duration.ofMillis(Long.MAX_VALUE)).plusMillis(1).toString();
            for (String other : new String[] {"wrong-token", "", null, Instant.MAX.toString(), Instant.MIN.toString(), overMaxMillis}) {
                assertFalse(watch.sameBirth(other), "token " + other);
            }
        }
    }
}
