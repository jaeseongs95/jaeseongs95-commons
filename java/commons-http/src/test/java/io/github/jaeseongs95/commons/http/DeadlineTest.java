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
import org.veridger.adapter.junit5.VeridgerCase;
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0412")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0413")
    void aBodyReadInTimeIsKept() throws IOException {
        try (InputStream body = Deadline.after(Duration.ofDays(1)).guard(new ByteArrayInputStream(new byte[] {1, 2, 3, 4}))) {
            assertEquals(2, body.skip(2));
            assertEquals(3, body.read());
            assertArrayEquals(new byte[] {4}, body.readAllBytes());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0414")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0415")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0416")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0417")
    void theTimeIsPositiveAndRunsOut() throws IOException {
        assertThrows(NullPointerException.class, () -> Deadline.after(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> Deadline.after(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> Deadline.after(Duration.ofMillis(-1)));
        assertThrows(NullPointerException.class, () -> Deadline.after(Duration.ofSeconds(1)).guard(nullValue()));
        assertThrows(NullPointerException.class, () -> Deadline.after(Duration.ofSeconds(1)).onExpiry(nullValue()));
        assertTrue(Deadline.after(Duration.ofDays(200_000)).remaining().compareTo(Duration.ofDays(364)) > 0);
        assertThrows(HttpTimeoutException.class, () -> over().remaining());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0418")
    void aClosedWatchLeavesItsActionUnrun() {
        AtomicBoolean ran = new AtomicBoolean();

        Deadline deadline = Deadline.after(Duration.ofDays(200_000));
        deadline.onExpiry(() -> ran.set(true)).close();
        assertFalse(ran.get());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0419")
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
