// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.Isolated;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The one time of a whole exchange and the time a body may be silent: after either nothing is read, and what still waits is ended. */
@VeridgerKind("UNIT")
// one test takes the whole common pool, which every test of the JVM shares
@Isolated
class DeadlineTest {
    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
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
        assertThrows(NullPointerException.class, () -> {
            try (Deadline.Watch watch = Deadline.after(Duration.ofSeconds(1)).onExpiry(nullValue())) {
                fail("expected NullPointerException, got " + watch);
            }
        });
        assertTrue(Deadline.after(Duration.ofDays(200_000)).remaining().compareTo(Duration.ofDays(364)) > 0);
        assertThrows(HttpTimeoutException.class, () -> over().remaining());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0418")
    void aClosedWatchLeavesItsActionUnrun() {
        try (ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1)) {
            timer.setRemoveOnCancelPolicy(true);
            Deadline deadline = Deadline.after(Duration.ofDays(200_000), System::nanoTime, Deadline.on(timer));
            Deadline.Watch watch = deadline.onExpiry(() -> { });
            assertEquals(1, timer.getQueue().size(), "the action is due");

            watch.close();

            assertTrue(timer.getQueue().isEmpty(), "a closed watch leaves nothing due");
        }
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

    // TODO-CASE a body under an idle time that delivers is read to its end
    @Test
    void aBodyThatDeliversIsReadToItsEnd() throws IOException {
        try (InputStream body = Deadline.none().guard(new ByteArrayInputStream(new byte[] {1, 2, 3}), Duration.ofSeconds(5))) {
            byte[] buffer = new byte[8];
            assertEquals(3, body.read(buffer));
            assertEquals(-1, body.read(buffer));
        }
    }

    // TODO-CASE a body that stays silent for the idle time is closed and its read fails
    @Test
    @Timeout(60)
    void aSilentBodyIsClosedAndTheReadFails() throws IOException {
        SilentInput silent = new SilentInput(null);
        try (InputStream body = Deadline.none().guard(silent, Duration.ofMillis(200))) {
            assertThrows(SocketTimeoutException.class, () -> body.read(new byte[4]));
            assertThrows(SocketTimeoutException.class, body::read, "a body given up stays given up");
        }
        assertTrue(silent.isClosed());
    }

    // TODO-CASE a failure of a body under an idle time is passed on as it is
    @Test
    void aFailureOfTheBodyIsPassedOn() throws IOException {
        IOException reset = new IOException("reset");
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw reset;
            }
        };
        try (InputStream body = Deadline.none().guard(broken, Duration.ofSeconds(5))) {
            assertSame(reset, assertThrows(IOException.class, () -> body.read(new byte[4])));
        }
    }

    // TODO-CASE an idle time below a millisecond is waited for in full, not cut to no time
    @Test
    @Timeout(60)
    void anIdleTimeBelowAMillisecondIsKept() throws IOException {
        Duration idle = Duration.ofNanos(950_000);
        for (int attempt = 0; attempt < 100; attempt++) {
            try (InputStream body = Deadline.none().guard(new SilentInput(null), idle)) {
                long start = System.nanoTime();
                assertThrows(SocketTimeoutException.class, () -> body.read(new byte[4]));
                assertTrue(System.nanoTime() - start >= idle.toNanos());
            }
        }
    }

    // TODO-CASE a silent body that also fails to close is told as silent and keeps the failure to close it
    @Test
    @Timeout(60)
    void aFailureToCloseASilentBodyIsKept() {
        IOException closeFailure = new IOException("close broke");
        InputStream body = Deadline.none().guard(new SilentInput(closeFailure), Duration.ofMillis(50));

        SocketTimeoutException silent = assertThrows(SocketTimeoutException.class, () -> body.read(new byte[4]));

        assertTrue(List.of(silent.getSuppressed()).contains(closeFailure));
        assertSame(closeFailure, assertThrows(IOException.class, body::close));
    }

    // TODO-CASE an unchecked failure of a body becomes an input failure
    @Test
    void anUncheckedFailureOfTheBodyIsAnIoFailure() throws IOException {
        IllegalStateException odd = new IllegalStateException("odd");
        InputStream broken = new InputStream() {
            @Override
            public int read() {
                throw odd;
            }
        };
        try (InputStream body = Deadline.none().guard(broken, Duration.ofSeconds(5))) {
            assertSame(odd, assertThrows(IOException.class, () -> body.read(new byte[4])).getCause());
        }
    }

    // TODO-CASE an error of the JVM in a read reaches the caller as it is
    @Test
    void anErrorOfTheJvmIsNoFailureOfTheBody() throws IOException {
        Error fatal = new InternalError("out of something");
        InputStream broken = new InputStream() {
            @Override
            public int read() {
                throw fatal;
            }
        };
        try (InputStream body = Deadline.none().guard(broken, Duration.ofSeconds(5))) {
            assertSame(fatal, assertThrows(Error.class, () -> body.read(new byte[4])));
        }
    }

    // TODO-CASE a read that fails on an interrupted thread closes the body and leaves the thread interrupted
    @Test
    void anInterruptedReadClosesTheBody() throws IOException {
        AtomicBoolean closed = new AtomicBoolean();
        InputStream stopped = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new InterruptedIOException("stopped");
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };
        try (InputStream body = Deadline.none().guard(stopped, Duration.ofSeconds(5))) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedIOException.class, () -> body.read(new byte[4]));
                assertTrue(closed.get());
            } finally {
                // the read left the flag set, and it is of this test only
                assertTrue(Thread.interrupted());
            }
        }
    }

    // TODO-CASE only the wait of a read counts against the idle time, however long the whole body takes
    @Test
    void onlyTheWaitOfAReadCountsAgainstTheIdleTime() throws IOException {
        ManualTime time = new ManualTime();
        AtomicReference<Duration> wait = new AtomicReference<>(Duration.ofSeconds(59));
        try (InputStream body = Deadline.none(time::schedule).guard(time.dripping(wait), Duration.ofSeconds(60))) {
            byte[] buffer = new byte[4];
            for (int read = 0; read < 100; read++) {
                assertEquals(1, body.read(buffer));
                time.pass(Duration.ofMinutes(10));
            }
            wait.set(Duration.ofSeconds(60));
            assertThrows(SocketTimeoutException.class, () -> body.read(buffer));
        }
        assertTrue(time.due.isEmpty(), "nothing is left due");
    }

    // TODO-CASE a body that never is silent still ends at the total time
    @Test
    void theTotalTimeEndsABodyThatIsNeverSilent() throws IOException {
        ManualTime time = new ManualTime();
        Deadline deadline = Deadline.after(Duration.ofHours(1), time.now::get, time::schedule);
        try (InputStream body = deadline.guard(time.dripping(new AtomicReference<>(Duration.ofMinutes(1))), Duration.ofMinutes(2))) {
            byte[] buffer = new byte[4];
            for (int read = 0; read < 59; read++) {
                assertEquals(1, body.read(buffer));
            }
            assertThrows(HttpTimeoutException.class, () -> body.read(buffer));
        }
    }

    // TODO-CASE a deadline without an end has nothing due and answers the longest time
    @Test
    void aDeadlineWithoutAnEndHasNothingDue() throws IOException {
        ManualTime time = new ManualTime();
        Deadline none = Deadline.none(time::schedule);

        try (Deadline.Watch _ = none.onExpiry(() -> { });
                InputStream body = none.guard(InputStream.nullInputStream())) {
            assertTrue(time.due.isEmpty());
            assertEquals(-1, body.read());
        }
        assertEquals(Duration.ofDays(365), none.remaining());
        assertThrows(IllegalArgumentException.class, () -> none.guard(InputStream.nullInputStream(), Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> none.guard(InputStream.nullInputStream(), Duration.ofMillis(-1)));
    }

    /** Delivers nothing until it is closed, which fails when {@code closeFailure} is given. */
    private static final class SilentInput extends InputStream {
        private final CountDownLatch closed = new CountDownLatch(1);
        private final @Nullable IOException closeFailure;

        SilentInput(@Nullable IOException closeFailure) {
            this.closeFailure = closeFailure;
        }

        boolean isClosed() {
            return closed.getCount() == 0;
        }

        @Override
        public int read() throws IOException {
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("closed", interrupted);
            }
            return -1;
        }

        @Override
        public void close() throws IOException {
            closed.countDown();
            if (closeFailure != null) {
                throw closeFailure;
            }
        }
    }

    /** A clock and scheduler that only a test moves. */
    private static final class ManualTime {
        final AtomicLong now = new AtomicLong();
        final List<Due> due = new ArrayList<>();

        private record Due(long at, Runnable action) {
        }

        Deadline.Watch schedule(long delayNanos, Runnable action) {
            Due entry = new Due(now.get() + delayNanos, action);
            due.add(entry);
            return () -> due.remove(entry);
        }

        void pass(Duration time) {
            long reached = now.addAndGet(time.toNanos());
            for (Due entry : List.copyOf(due)) {
                if (entry.at() <= reached && due.remove(entry)) {
                    entry.action().run();
                }
            }
        }

        /** A body that never ends and delivers one byte after each wait. */
        InputStream dripping(AtomicReference<Duration> wait) {
            return new InputStream() {
                @Override
                public int read() {
                    pass(wait.get());
                    return 'x';
                }

                @Override
                public int read(byte[] buffer, int offset, int length) {
                    buffer[offset] = (byte) read();
                    return 1;
                }
            };
        }
    }
}
