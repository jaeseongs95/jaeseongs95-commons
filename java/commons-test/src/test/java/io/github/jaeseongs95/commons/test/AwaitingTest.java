// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    // TODO-CASE within answers true at the first look at which the condition holds and looks no more.
    @Test
    void withinStopsAtTheFirstLookThatHolds() throws Exception {
        AtomicInteger looks = new AtomicInteger();

        assertTrue(Awaiting.within(() -> looks.incrementAndGet() == 3, LONG));

        assertEquals(3, looks.get());
    }

    // TODO-CASE within answers false when the limit passes, after more than one look.
    @Test
    void withinGivesUpAtTheLimit() throws Exception {
        AtomicInteger looks = new AtomicInteger();
        long start = System.nanoTime();

        assertFalse(Awaiting.within(() -> {
            looks.incrementAndGet();
            return false;
        }, Duration.ofSeconds(1)));

        assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(1)) >= 0);
        assertTrue(looks.get() > 2, "looks: " + looks.get());
    }

    // TODO-CASE A failed until names what was awaited and the limit, and a true condition passes.
    @Test
    void aFailureNamesWhatWasAwaitedAndTheLimit() throws Exception {
        AssertionError failure = assertThrows(AssertionError.class, () -> Awaiting.until(() -> false, Duration.ofMillis(20), "the address file"));
        assertTrue(failure.getMessage().contains("the address file") && failure.getMessage().contains("20 ms"), failure.getMessage());
        Awaiting.until(() -> true, Duration.ofMillis(20), "a true condition");
    }

    // TODO-CASE holdsFor looks during the whole duration and answers true when the condition held at every look.
    @Test
    void holdsForLooksDuringTheWholeTime() throws Exception {
        AtomicInteger looks = new AtomicInteger();
        long start = System.nanoTime();

        assertTrue(Awaiting.holdsFor(() -> looks.incrementAndGet() > 0, Duration.ofSeconds(1)));

        assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(1)) >= 0);
        assertTrue(looks.get() > 2, "looks: " + looks.get());
    }

    // TODO-CASE holdsFor answers false at the first look at which the condition no longer holds.
    @Test
    void holdsForStopsAtTheFirstLookThatFails() throws Exception {
        AtomicInteger looks = new AtomicInteger();

        assertFalse(Awaiting.holdsFor(() -> looks.incrementAndGet() < 3, LONG));

        assertEquals(3, looks.get());
    }

    // TODO-CASE What a condition of within throws reaches the test unchanged.
    @Test
    void theExceptionOfTheConditionReachesTheTest() {
        IOException broken = new IOException("unreadable");

        assertSame(broken, assertThrows(IOException.class, () -> Awaiting.within(() -> {
            throw broken;
        }, LONG)));
    }

    // TODO-CASE An interrupted wait or hang ends with InterruptedException.
    @Test
    void anInterruptedWaitEnds() {
        Thread.currentThread().interrupt();
        assertThrows(InterruptedException.class, () -> Awaiting.within(() -> false, LONG));
        Thread.currentThread().interrupt();
        assertThrows(InterruptedException.class, () -> Awaiting.hang(LONG));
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
