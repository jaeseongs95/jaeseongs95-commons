// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** The one time of a whole exchange: after it nothing is read, and what still waits is ended. */
@VeridgerKind("UNIT")
class DeadlineTest {
    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    private static Deadline over() {
        AtomicLong now = new AtomicLong();
        Deadline deadline = Deadline.after(Duration.ofNanos(1), now::get);
        now.set(2);
        return deadline;
    }

    // TODO-CASE A body that stops arriving is closed at the deadline and its read is a timeout, not an end.
    @Test
    @Timeout(60)
    void aBodyThatStopsArrivingIsATimeout() throws IOException {
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                Socket client = new Socket(listener.getInetAddress(), listener.getLocalPort());
                Socket sender = listener.accept();
                InputStream body = Deadline.after(Duration.ofMillis(200)).guard(client.getInputStream())) {
            sender.getOutputStream().write('[');
            sender.getOutputStream().flush();

            assertThrows(HttpTimeoutException.class, body::readAllBytes);
        }
    }

    // TODO-CASE A body read and skipped in time is kept as it is.
    @Test
    void aBodyReadInTimeIsKept() throws IOException {
        try (InputStream body = Deadline.after(Duration.ofDays(1)).guard(new ByteArrayInputStream(new byte[] {1, 2, 3, 4}))) {
            assertEquals(2, body.skip(2));
            assertEquals(3, body.read());
            assertArrayEquals(new byte[] {4}, body.readAllBytes());
        }
    }

    // TODO-CASE After the deadline a read and a skip are timeouts even when the body answers.
    @Test
    void afterTheDeadlineNothingIsRead() throws IOException {
        try (InputStream body = over().guard(new ByteArrayInputStream(new byte[] {1, 2, 3}))) {
            assertThrows(HttpTimeoutException.class, () -> body.skip(2));
            assertThrows(HttpTimeoutException.class, body::read);
            assertThrows(HttpTimeoutException.class, body::readAllBytes);
        }
        try (InputStream empty = over().guard(InputStream.nullInputStream())) {
            assertThrows(HttpTimeoutException.class, empty::read, "the end of the body is not answered either");
        }
    }

    // TODO-CASE A skip that waits at the deadline ends as a timeout whose cause is the failure of the closed body.
    @Test
    @Timeout(60)
    void aWaitingSkipIsEnded() throws IOException {
        IOException closed = new IOException("stream closed");
        CountDownLatch closing = new CountDownLatch(1);
        InputStream waiting = new InputStream() {
            @Override
            public int read() throws IOException {
                throw closed;
            }

            @Override
            public long skip(long count) throws IOException {
                try {
                    closing.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                throw closed;
            }

            @Override
            public void close() {
                closing.countDown();
            }
        };

        try (InputStream body = Deadline.after(Duration.ofMillis(50)).guard(waiting)) {
            assertSame(closed, assertThrows(HttpTimeoutException.class, () -> body.skip(2)).getCause());
        }
    }

    // TODO-CASE A body that cannot be closed at the deadline is still a timeout to its reader.
    @Test
    @Timeout(60)
    void aBodyThatCannotBeClosedIsStillATimeout() throws Exception {
        CountDownLatch closing = new CountDownLatch(1);
        AtomicBoolean refuse = new AtomicBoolean(true);
        InputStream stuck = new InputStream() {
            @Override
            public int read() {
                return -1;
            }

            @Override
            public void close() throws IOException {
                closing.countDown();
                if (refuse.get()) {
                    throw new IOException("cannot close");
                }
            }
        };

        try (InputStream body = Deadline.after(Duration.ofMillis(20)).guard(stuck)) {
            assertTrue(closing.await(30, TimeUnit.SECONDS), "the body is closed when the time passes");
            assertThrows(HttpTimeoutException.class, body::read);
            refuse.set(false);
        }
    }

    // TODO-CASE Only a positive time makes a deadline, a very long one is counted, and remaining time runs out.
    @Test
    void theTimeIsPositiveAndRunsOut() throws IOException {
        assertThrows(NullPointerException.class, () -> Deadline.after(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> Deadline.after(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> Deadline.after(Duration.ofMillis(-1)));
        assertThrows(NullPointerException.class, () -> Deadline.after(Duration.ofSeconds(1)).guard(nullValue()));
        assertThrows(NullPointerException.class, () -> Deadline.after(Duration.ofSeconds(1)).onExpiry(nullValue()));
        assertTrue(Deadline.after(Duration.ofDays(200_000)).remaining().compareTo(Duration.ofDays(364)) > 0);
        assertThrows(HttpTimeoutException.class, () -> over().remaining());
    }

    // TODO-CASE A watch that is closed before the deadline leaves its action unrun.
    @Test
    void aClosedWatchLeavesItsActionUnrun() {
        AtomicBoolean ran = new AtomicBoolean();

        Deadline deadline = Deadline.after(Duration.ofDays(200_000));
        deadline.onExpiry(() -> ran.set(true)).close();
        assertFalse(ran.get());
    }

    // TODO-CASE An expired action runs although the common pool is saturated.
    @Test
    @Timeout(60)
    void anActionRunsWhenTheCommonPoolIsSaturated() throws InterruptedException {
        int workers = Math.max(2, ForkJoinPool.getCommonPoolParallelism() + 2);
        CountDownLatch entered = new CountDownLatch(ForkJoinPool.getCommonPoolParallelism());
        CountDownLatch release = new CountDownLatch(1);
        List<ForkJoinTask<?>> hogs = new ArrayList<>();
        try (ForkJoinPool commonPool = ForkJoinPool.commonPool()) {
            for (int i = 0; i < workers; i++) {
                hogs.add(commonPool.submit(() -> {
                    entered.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            try {
                // The limits below only end a hung test: the workers stay taken until the action has run.
                entered.await();
                CountDownLatch ran = new CountDownLatch(1);
                try (Deadline.Watch watch = Deadline.after(Duration.ofMillis(50)).onExpiry(ran::countDown)) {
                    assertTrue(ran.await(30, TimeUnit.SECONDS), "must fire without waiting on ForkJoinPool.commonPool(): " + watch);
                }
            } finally {
                release.countDown();
                hogs.forEach(ForkJoinTask::join);
            }
        }
    }
}
