// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** Ports, the clock a test moves and tasks that run together. */
@Timeout(60)
@VeridgerKind("UNIT")
class RunningFixturesTest {
    private static final Duration LONG = Duration.ofSeconds(30);

    // TODO-CASE Each port is free for its caller and the port after it stays claimed.
    @Test
    void aPortIsFreeAndItsClaimIsHeld() throws IOException {
        int first = LoopbackPorts.next();
        int second = LoopbackPorts.next();

        assertNotEquals(first, second);
        new ServerSocket(first, 1, InetAddress.getLoopbackAddress()).close();
        assertThrows(IOException.class, () -> new ServerSocket(first + 1, 1, InetAddress.getLoopbackAddress()).close());
    }

    // TODO-CASE Advancing moves the clock and the ticker, setting the time moves the clock only, and a view in another zone shares the time.
    @Test
    void theClockAndTheTickerMoveAsTimeDoes() {
        MutableClock clock = new MutableClock(Instant.EPOCH);
        var other = clock.withZone(ZoneOffset.ofHours(9));

        clock.advance(Duration.ofSeconds(2));
        clock.jumpWallClock(Duration.ofSeconds(3));

        assertEquals(Instant.ofEpochSecond(5), other.instant());
        assertEquals(2_000_000_000L, clock.ticker().getAsLong());
        clock.set(Instant.ofEpochSecond(1));
        assertEquals(Instant.ofEpochSecond(1), clock.instant());
        assertEquals(2_000_000_000L, clock.ticker().getAsLong());
        assertEquals(ZoneOffset.ofHours(9), other.getZone());
    }

    // TODO-CASE Tasks start together, every failure is collected and values fails with all of them.
    @Test
    void tasksRunTogetherAndEveryFailureIsCollected() throws InterruptedException {
        CountDownLatch both = new CountDownLatch(2);
        Callable<String> waiting = () -> {
            both.countDown();
            return both.await(30, java.util.concurrent.TimeUnit.SECONDS) ? "together" : "alone";
        };
        Callable<String> failing = () -> {
            throw new IllegalStateException("boom");
        };

        assertEquals(List.of("together", "together"), Parallel.values(Parallel.all(List.of(waiting, waiting), LONG)));
        List<Parallel.Outcome<String>> outcomes = Parallel.all(List.of(failing, () -> "fine", failing), 1, LONG);
        assertFalse(outcomes.getFirst().succeeded());
        assertEquals("fine", outcomes.get(1).value());
        AssertionError failure = assertThrows(AssertionError.class, () -> Parallel.values(outcomes));
        assertEquals(1, failure.getSuppressed().length);
    }

    // TODO-CASE A task that does not end fails the run within the limit and is interrupted.
    @Test
    void aStuckTaskFailsTheRunAndIsInterrupted() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        Callable<String> stuck = () -> {
            try {
                Thread.sleep(Duration.ofMinutes(5));
            } catch (InterruptedException stop) {
                interrupted.countDown();
                throw stop;
            }
            return "ended";
        };

        assertThrows(AssertionError.class, () -> Parallel.all(List.of(stuck), Duration.ofMillis(200)));

        assertTrue(interrupted.await(30, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals("done", Parallel.start(() -> "done").get());
    }
}
