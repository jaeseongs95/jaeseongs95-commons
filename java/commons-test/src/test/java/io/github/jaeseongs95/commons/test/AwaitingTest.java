// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** What a test that waits relies on: the first answer ends the wait, no answer in time fails with what was waited for, and a failing look is not waited out. */
@Timeout(60)
class AwaitingTest {
    private static final Duration LONG = Duration.ofSeconds(30);

    @TempDir
    Path work;

    @Test
    void theFirstAnswerIsReturnedAndNoLookFollowsIt() throws InterruptedException {
        AtomicInteger looks = new AtomicInteger();

        String answer = Awaiting.answer(() -> Optional.of("seen " + looks.incrementAndGet()), Duration.ZERO, "an answer that is there");

        assertEquals("seen 1", answer);
        assertEquals(1, looks.get(), "an answer that is there at once is taken even with no time left");
    }

    @Test
    void theLookIsRepeatedUntilItAnswersOnTheCallersThread() throws InterruptedException {
        AtomicInteger looks = new AtomicInteger();
        Thread caller = Thread.currentThread();

        Awaiting.until(() -> {
            assertSame(caller, Thread.currentThread());
            return looks.incrementAndGet() == 3;
        }, LONG, "the third look");

        assertEquals(3, looks.get());
    }

    @Test
    void noAnswerWithinTheLimitFailsAndNamesWhatWasWaitedFor() {
        AssertionError failure = assertThrows(AssertionError.class, () -> Awaiting.until(() -> false, Duration.ZERO, "the thing that never comes"));

        assertTrue(failure.getMessage().contains("the thing that never comes"), failure.getMessage());
    }

    @Test
    void aLookThatFailsEndsTheWaitWithItsFailure() {
        AtomicInteger looks = new AtomicInteger();
        IOException broken = new IOException("broken look");
        AssertionError wrapped = assertThrows(AssertionError.class, () -> Awaiting.answer(() -> {
            looks.incrementAndGet();
            throw broken;
        }, LONG, "a broken look"));
        assertSame(broken, wrapped.getCause());
        assertEquals(1, looks.get(), "a failure is not looked at again");

        IllegalStateException unchecked = new IllegalStateException("unchecked");
        assertSame(unchecked, assertThrows(IllegalStateException.class, () -> Awaiting.answer(() -> {
            throw unchecked;
        }, LONG, "an unchecked failure")));
        assertInstanceOf(InterruptedException.class, assertThrows(InterruptedException.class, () -> Awaiting.answer(() -> {
            throw new InterruptedException("stop");
        }, LONG, "an interrupted look")));
    }

    @Test
    void aFileIsWaitedForUntilItIsThereAndItsTextUntilItHasOne() throws Exception {
        Path file = work.resolve("said.txt");
        assertThrows(AssertionError.class, () -> Awaiting.file(file, Duration.ZERO));
        assertThrows(AssertionError.class, () -> Awaiting.textOf(file, Duration.ZERO));

        Files.writeString(file, " \n");
        Awaiting.file(file, Duration.ZERO);
        assertThrows(AssertionError.class, () -> Awaiting.textOf(file, Duration.ZERO), "a file with blanks only has no text yet");

        Files.writeString(file, "  ready \n");
        assertEquals("ready", Awaiting.textOf(file, Duration.ZERO));
    }
}
