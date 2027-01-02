// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ThreadFactory;
import java.util.Objects;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * What is kept of the output of a command (the first and the last bytes in memory, every byte in a log file up to its limit). It also shows what it does about a process that holds the
 * pipes of the output after the command ended. The processes are real JVMs; the order of what happens is fixed by files the programs write and wait for, and no time is asserted (a
 * wait has a deadline only so that a failure ends the test).
 */
@VeridgerKind("UNIT")
class ProcessOutputTest {
    private static final int HEAD_BYTES = 64 * 1024;
    private static final int TAIL_BYTES = 256 * 1024;
    private static final int MEMORY = HEAD_BYTES + TAIL_BYTES;
    private static final long BIG = 64L * 1024 * 1024;
    private static final String LAST_LINE = "the command's last line";
    private static final AtomicInteger FILES = new AtomicInteger();

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0850")
    void whatIsKeptDoesNotShowTheOutputWhenItIsPrinted() {
        byte[] head = "a password".getBytes(StandardCharsets.UTF_8);
        byte[] tail = "a token".getBytes(StandardCharsets.UTF_8);

        ProcessOutput.Kept kept = new ProcessOutput.Kept(head, tail, 17, false, null);
        String printed = kept.toString();

        for (byte[] part : List.of(head, tail)) {
            assertFalse(printed.contains(new String(part, StandardCharsets.UTF_8)), printed);
            assertFalse(printed.contains(Arrays.toString(part)), printed);
        }

        // Defensive copy and validation on Kept
        head[0] = 'X';
        tail[0] = 'Y';
        assertEquals("a password", new String(kept.head(), StandardCharsets.UTF_8));
        assertEquals("a token", new String(kept.tail(), StandardCharsets.UTF_8));
        byte[] leakedHead = kept.head();
        leakedHead[0] = 'Z';
        assertEquals("a password", new String(kept.head(), StandardCharsets.UTF_8));
        byte[] leakedTail = kept.tail();
        leakedTail[0] = 'W';
        assertEquals("a token", new String(kept.tail(), StandardCharsets.UTF_8));

        assertThrows(NullPointerException.class, () -> new ProcessOutput.Kept(nullValue(), new byte[0], 0, false, null));
        assertThrows(NullPointerException.class, () -> new ProcessOutput.Kept(new byte[0], nullValue(), 0, false, null));
        assertThrows(IllegalArgumentException.class, () -> new ProcessOutput.Kept(new byte[0], new byte[0], -1, false, null));
        assertThrows(IllegalArgumentException.class, () -> new ProcessOutput.Kept(new byte[2], new byte[2], 3, false, null));
    }

    @TempDir
    Path logs;

    /** A log file of its own, with a limit no case here reaches. */
    private LogFile log() throws IOException {
        return LogFile.create(logs.resolve("log-" + FILES.incrementAndGet() + ".log"), BIG);
    }

    private ProcessOutput output(InputStream stdout, InputStream stderr, Duration grace) throws IOException {
        return new ProcessOutput(stdout, stderr, grace, log(), log(), HEAD_BYTES, TAIL_BYTES);
    }

    private static byte[] pattern(int length) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) ('a' + (i * 7 + i / 251) % 26);
        }
        return bytes;
    }

    /** The size of all the log files made in this test, together. */
    private long totalLogBytes() throws IOException {
        long total = 0;
        try (java.util.stream.Stream<Path> files = Files.list(logs)) {
            for (Path file : files.toList()) {
                total += Files.size(file);
            }
        }
        return total;
    }

    private static byte[] joined(ProcessOutput.Kept kept) {
        byte[] both = Arrays.copyOf(kept.head(), kept.head().length + kept.tail().length);
        System.arraycopy(kept.tail(), 0, both, kept.head().length, kept.tail().length);
        return both;
    }

    /**
     * Starts Holder, which has the pipes of the command's output, waits until Holder says it wrote two mebibytes, writes one more line and ends. Holder is not killed by anything
     * and keeps the pipes open after this command ended.
     */
    private static final String LEADER = """
            public class Leader {
                public static void main(String[] args) throws Exception {
                    String launcher = ProcessHandle.current().info().command().orElseThrow();
                    Process holder = new ProcessBuilder(launcher, "@HEAP@", args[0] + ".java").redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT).start();
                    java.nio.file.Files.writeString(java.nio.file.Path.of("holder.pid"), Long.toString(holder.pid()));
                    while (!java.nio.file.Files.exists(java.nio.file.Path.of("wrote.txt"))) {
                        Thread.sleep(20);
                    }
                    System.out.print("the command's last line");
                    System.out.flush();
                }
            }
            """.replace("@HEAP@", ChildPrograms.JAVA_HEAP);
    /**
     * Writes two mebibytes to the pipe it inherited, says so in a file, and writes on until the write fails; the failure is written to a file too, and it ends. After the two
     * mebibytes it writes a chunk every few milliseconds, not as fast as it can: on Linux the JDK reads what is in the pipe of a process that has just ended until the pipe is
     * empty, and a writer that refills it as fast as it is read would keep that read going.
     */
    private static final String FLOODING_HOLDER = """
            public class FloodingHolder {
                public static void main(String[] args) throws Exception {
                    java.io.FileOutputStream out = new java.io.FileOutputStream(java.io.FileDescriptor.out);
                    byte[] chunk = new byte[8192];
                    java.util.Arrays.fill(chunk, (byte) 'x');
                    for (int written = 0; written < 2 * 1024 * 1024; written += chunk.length) {
                        out.write(chunk);
                    }
                    java.nio.file.Files.writeString(java.nio.file.Path.of("wrote.txt"), "wrote");
                    try {
                        while (true) {
                            out.write(chunk);
                            Thread.sleep(5);
                        }
                    } catch (java.io.IOException brokenPipe) {
                        java.nio.file.Files.writeString(java.nio.file.Path.of("broken.txt"), "broken");
                    }
                }
            }
            """;
    /** Says it holds the pipes in a file and sleeps ten minutes without writing. */
    private static final String QUIET_HOLDER = """
            public class QuietHolder {
                public static void main(String[] args) throws Exception {
                    java.nio.file.Files.writeString(java.nio.file.Path.of("wrote.txt"), "holds");
                    Thread.sleep(600_000);
                }
            }
            """;

    private static Process startLeader(Path folder, String holder) throws IOException {
        Files.writeString(folder.resolve("Leader.java"), LEADER);
        Process leader = new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "Leader.java", holder).directory(folder.toFile()).start();
        leader.getOutputStream().close();
        return leader;
    }

    /**
     * A pipe that a process holds open and writes nothing to: the bytes it was given, then nothing. A read with nothing in the pipe waits for good, and closing the stream does not
     * wake it (the JDK on Linux), so a reader that makes such a read is left parked until {@link #freeParkedReads()}; one that asks {@code available()} first never does.
     */
    @NullMarked
    private static final class SilentPipe extends InputStream {
        private final ByteArrayInputStream given;
        private final CountDownLatch never = new CountDownLatch(1);
        private final AtomicInteger parkedReads = new AtomicInteger();
        private final CountDownLatch taken = new CountDownLatch(1);
        private volatile boolean closed;

        SilentPipe() {
            this.given = new ByteArrayInputStream(LAST_LINE.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public int available() throws IOException {
            if (closed) {
                throw new IOException("Stream closed");
            }
            int left = given.available();
            if (left == 0) {
                // the reader asks again once it has kept what it read
                taken.countDown();
            }
            return left;
        }

        void awaitTaken() {
            try {
                taken.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }

        @Override
        public int read() {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] into, int offset, int length) {
            if (given.available() > 0) {
                return given.read(into, offset, length);
            }
            parkedReads.incrementAndGet();
            try {
                never.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return -1;
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean closed() {
            return closed;
        }

        int parkedReads() {
            return parkedReads.get();
        }

        void freeParkedReads() {
            never.countDown();
        }
    }

    /**
     * A pipe that a process writes to faster than it is read: there is always more in it. It says when the reader has taken in more than the memory keeps: the first read after
     * the bytes it handed out passed that, so the reader has already counted them.
     */
    @NullMarked
    private static final class FullPipe extends InputStream {
        private volatile boolean closed;
        private final AtomicInteger handedOut = new AtomicInteger();
        private final CountDownLatch tookInMoreThanTheMemory = new CountDownLatch(1);

        @Override
        public int available() throws IOException {
            if (closed) {
                throw new IOException("Stream closed");
            }
            return READ_AT_A_TIME;
        }

        @Override
        public int read() {
            return 'x';
        }

        @Override
        public int read(byte[] into, int offset, int length) {
            if (handedOut.get() > MEMORY) {
                tookInMoreThanTheMemory.countDown();
            }
            int count = Math.min(length, READ_AT_A_TIME);
            Arrays.fill(into, offset, offset + count, (byte) 'x');
            handedOut.addAndGet(count);
            return count;
        }

        @Override
        public void close() {
            closed = true;
        }

        boolean closed() {
            return closed;
        }

        boolean awaitTookInMoreThanTheMemory() throws InterruptedException {
            return tookInMoreThanTheMemory.await(30, TimeUnit.SECONDS);
        }
    }

    private static final int READ_AT_A_TIME = 8192;

    @Test
    @VeridgerCase("CF-TC-UNIT-0851")
    void aPipeThatAProcessHoldsOpenAndWritesNothingToIsReadAndClosedAndNoReaderWaitsOnIt() throws IOException {
        SilentPipe silent = new SilentPipe();
        try {
            ProcessOutput output = output(silent, new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(1));
            // Without this wait the case would ask that the reader's virtual thread had run within the grace of finish(), which nothing orders.
            silent.awaitTaken();

            output.finish(UnaryOperator.identity());

            assertEquals(LAST_LINE, new String(joined(output.stdout()), StandardCharsets.UTF_8), "what was in the pipe when the command ended is kept");
            assertTrue(silent.closed(), "the reader closed the pipe it read, so the process that holds it gets a broken pipe");
            assertEquals(0, silent.parkedReads(), "no read was made that waits for a process that writes nothing: such a read does not end and holds the thread and the pipe");
        } finally {
            silent.freeParkedReads();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0852")
    void aPipeThatIsNeverEmptyIsClosedWhenTheGraceIsOverAndTheMemoryKeepsTheFirstAndTheLastBytesOnly() throws IOException, InterruptedException {
        FullPipe full = new FullPipe();
        ProcessOutput output = output(full, new ByteArrayInputStream(new byte[0]), Duration.ofMillis(200));
        // The command wrote more than the memory keeps before it ended: the reader took it in while the command ran. Without this wait the case would ask that the reader's
        // virtual thread had run within the 200 ms grace of finish(), which nothing orders (a reader first scheduled after the grace takes nothing, as the release says).
        assertTrue(full.awaitTookInMoreThanTheMemory(), "the reader takes in what the running command writes");
        assertTrue(output.stdout().total() > MEMORY);

        output.finish(UnaryOperator.identity());

        assertTrue(full.closed(), "released: the reader ended and closed the pipe although it was never empty");
        ProcessOutput.Kept kept = output.stdout();
        assertEquals(HEAD_BYTES, kept.head().length, "the first bytes are kept");
        assertEquals(TAIL_BYTES, kept.tail().length, "so are the last");
        assertTrue(kept.total() > MEMORY && kept.omitted() == kept.total() - MEMORY, "the bytes between are counted, not kept");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0853")
    void theReadersAreWaitedForOnlyOnceHoweverOftenTheRunFinishesTheOutput() throws IOException {
        ProcessOutput output = output(new ByteArrayInputStream(new byte[] {'x'}), new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30));
        AtomicInteger waits = new AtomicInteger();
        output.finish(grace -> {
            waits.incrementAndGet();
            return grace;
        });
        assertTrue(waits.get() > 0, "the first call asks how long it may wait for the readers");

        output.finish(_ -> {
            throw new AssertionError("a call after the first asks for time to wait");
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0854")
    void whatFitsInTheMemoryIsKeptWholeAndOneByteMoreLeavesOneByteOutOfTheMiddle() throws IOException {
        byte[] exact = pattern(MEMORY);
        ProcessOutput whole = output(new ByteArrayInputStream(exact), new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30)).finish(UnaryOperator.identity());
        ProcessOutput.Kept all = whole.stdout();
        assertEquals(0, all.omitted(), "exactly the memory is not past it");
        assertArrayEquals(exact, joined(all), "head and tail together are all of it, in order");
        assertEquals(MEMORY, all.total());
        assertFalse(all.logTruncated());

        byte[] over = pattern(MEMORY + 1);
        ProcessOutput.Kept cut = output(new ByteArrayInputStream(new byte[0]), new ByteArrayInputStream(over), Duration.ofSeconds(30)).finish(UnaryOperator.identity()).stderr();
        assertEquals(1, cut.omitted());
        assertArrayEquals(Arrays.copyOfRange(over, 0, HEAD_BYTES), cut.head());
        assertArrayEquals(Arrays.copyOfRange(over, over.length - TAIL_BYTES, over.length), cut.tail());
        assertEquals(0, whole.stderr().total(), "the other stream has nothing");
    }

    /** A pipe that hands out at most as many bytes at a time as it is told, as one a program writes small pieces to. */
    @NullMarked
    private static class SmallPieces extends ByteArrayInputStream {
        private final int piece;

        SmallPieces(byte[] data, int piece) {
            super(data);
            this.piece = piece;
        }

        @Override
        public synchronized int available() {
            return Math.min(piece, super.available());
        }
    }

    /** The memory of the last bytes is no multiple of the pieces, so it is full in the middle of one, at another place each time it is filled. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0855")
    @ValueSource(ints = {5000, 8191})
    void theFirstAndTheLastBytesAreRightWhereverTheReadsEnd(int piece) throws IOException {
        byte[] data = pattern(1_000_003);
        ProcessOutput.Kept kept = output(new SmallPieces(data, piece), new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30)).finish(UnaryOperator.identity()).stdout();

        assertEquals(data.length, kept.total());
        assertEquals(data.length - MEMORY, kept.omitted());
        assertArrayEquals(Arrays.copyOfRange(data, 0, HEAD_BYTES), kept.head());
        assertArrayEquals(Arrays.copyOfRange(data, data.length - TAIL_BYTES, data.length), kept.tail());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0856")
    void theLogFileTakesEveryByteUpToItsLimitAndThenOnlyMarksWhileTheMemoryKeepsReading() throws IOException {
        byte[] data = pattern(300_000);
        Path file = logs.resolve("limited.log");
        LogFile limited = LogFile.create(file, 1000);
        ProcessOutput output = new ProcessOutput(new ByteArrayInputStream(data), new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30), limited, log(), HEAD_BYTES, TAIL_BYTES).finish(UnaryOperator.identity());

        ProcessOutput.Kept kept = output.stdout();
        assertTrue(kept.logTruncated());
        assertFalse(output.stderr().logTruncated(), "the other stream's file is not marked");
        assertArrayEquals(Arrays.copyOf(data, 1000), Files.readAllBytes(file), "the file stops at its limit");
        assertEquals(data.length, kept.total(), "every byte was read although the file stopped");
        assertArrayEquals(data, joined(kept), "and what is in memory is all of it (it fits)");
    }

    /** The log file is removed after the first piece was written; the file system of the test then fails a write to it. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0857")
    void aLogFileThatFailsInTheMiddleMarksTheStreamAndTheReaderGoesOn() throws IOException {
        byte[] data = pattern(50_000);
        Path file = logs.resolve("removed.log");
        LogFile failing = LogFile.create(new ObservedFileSystem(file.getFileSystem()).wrap(file), BIG);
        InputStream removesTheLog = new SmallPieces(data, 10_000) {
            @Override
            public synchronized int read(byte[] into, int offset, int length) {
                if (pos > 0) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException notRemoved) {
                        throw new UncheckedIOException(notRemoved);
                    }
                }
                return super.read(into, offset, length);
            }
        };

        ProcessOutput output = new ProcessOutput(removesTheLog, new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30), failing, log(), HEAD_BYTES, TAIL_BYTES).finish(UnaryOperator.identity());

        ProcessOutput.Kept kept = output.stdout();
        assertTrue(kept.logTruncated(), "bytes that could not be logged are marked");
        assertArrayEquals(data, joined(kept), "the memory has them all");
        assertFalse(output.stderr().logTruncated(), "the other stream's file is not marked");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0858")
    void aDetachedProcessThatHoldsThePipeDoesNotKeepTheReadOpenGetsABrokenPipeAndNothingPastTheLimitIsKept(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("FloodingHolder.java"), FLOODING_HOLDER);
        Process leader = startLeader(folder, "FloodingHolder");
        long holder = -1;
        try {
            ProcessOutput output = ProcessOutput.of(leader, Duration.ofMillis(300), log(), log(), HEAD_BYTES, TAIL_BYTES);
            leader.onExit().get(90, TimeUnit.SECONDS);
            holder = ChildPrograms.awaitPid(folder.resolve("holder.pid"));
            assertTrue(Files.exists(folder.resolve("wrote.txt")), "the holder wrote past the limit before the command ended");

            // The holder has the pipes open and writes on, so the streams never reach their end: finish() answers because its grace is over, and it releases them.
            output.finish(UnaryOperator.identity());

            ProcessOutput.Kept kept = output.stdout();
            assertTrue(kept.total() >= 2L * 1024 * 1024, "the holder wrote two mebibytes before the command ended: " + kept.total());
            assertEquals(HEAD_BYTES, kept.head().length, "the first bytes are kept");
            assertEquals(TAIL_BYTES, kept.tail().length, "and the last");
            assertEquals(0, output.stderr().total());
            assertEquals(kept.total(), totalLogBytes(), "the log files hold every byte that was read");

            // The read end is closed: the holder, which never stops writing by itself, gets a broken pipe and ends.
            ProcessHandle.of(holder).ifPresent(handle -> handle.onExit().orTimeout(90, TimeUnit.SECONDS).join());
            assertTrue(Files.exists(folder.resolve("broken.txt")), "the holder ended because its write failed");
            ReleasedFolder.await(folder);
        } finally {
            leader.destroyForcibly();
            if (holder > 0) {
                ProcessHandle.of(holder).ifPresent(ProcessHandle::destroyForcibly);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0859")
    void theWaitsOfFinishAreWithinWhatIsLeftOfTheDeadlineOfTheStopThoughTheGraceIsLonger() throws Exception {
        FullPipe full = new FullPipe();
        // a grace for each of the two waits, and a pipe that is never empty: without the deadline the reader is waited for the whole grace, twice (a finish that keeps the deadline has
        // ended before even one grace is over)
        Duration grace = Duration.ofSeconds(30);
        ProcessOutput output = output(full, new ByteArrayInputStream(new byte[0]), grace);
        StopDeadline stop = new StopDeadline(Duration.ofMillis(100));
        stop.arm();

        assertTimeoutPreemptively(grace, () -> output.finish(stop::limit));

        assertEquals(Duration.ZERO, stop.remaining(), "the reader was waited for as long as the deadline left");
        ChildPrograms.awaitCondition(full::closed, "the reader, released, to close the pipe");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0860")
    void theOutputOfTheCommandIsKeptWholeAlthoughADetachedProcessHoldsThePipe(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("QuietHolder.java"), QUIET_HOLDER);
        Process leader = startLeader(folder, "QuietHolder");
        long holder = -1;
        try {
            ProcessOutput output = ProcessOutput.of(leader, Duration.ofSeconds(2), log(), log(), HEAD_BYTES, TAIL_BYTES);
            leader.onExit().get(90, TimeUnit.SECONDS);
            holder = ChildPrograms.awaitPid(folder.resolve("holder.pid"));

            output.finish(UnaryOperator.identity());

            assertEquals(LAST_LINE, new String(joined(output.stdout()), StandardCharsets.UTF_8));
            assertEquals(0, output.stdout().omitted());
            assertTrue(ProcessHandle.of(holder).map(ProcessHandle::isAlive).orElse(false), "the holder is not touched by the output: nothing here looked for it");

            // The holder writes nothing, so a reader that waited for the end of the pipe would still be parked in its read, with the stream's monitor, and the stream could be asked
            // nothing. Both streams are closed and answer at once (the deadline is only so that a failure ends the test instead of hanging it).
            assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
                assertThrows(IOException.class, leader.getInputStream()::available, "the pipe of stdout was closed by its reader");
                assertThrows(IOException.class, leader.getErrorStream()::available, "the pipe of stderr was closed by its reader");
            });
        } finally {
            leader.destroyForcibly();
            if (holder > 0) {
                ProcessHandle.of(holder).ifPresent(ProcessHandle::destroyForcibly);
                ProcessHandle.of(holder).ifPresent(handle -> handle.onExit().join());
            }
        }
        ReleasedFolder.await(folder);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0861")
    void supportsZeroHeadOrTailLimitsAndHugeDrainGrace() throws IOException {
        byte[] data = pattern(128);
        ProcessOutput zeroHead = new ProcessOutput(new ByteArrayInputStream(data), new ByteArrayInputStream(new byte[0]),
                Duration.ofDays(200_000), log(), log(), 0, 16).finish(UnaryOperator.identity());
        assertEquals(0, zeroHead.stdout().head().length);
        assertArrayEquals(Arrays.copyOfRange(data, data.length - 16, data.length), zeroHead.stdout().tail());
        assertEquals(data.length - 16, zeroHead.stdout().omitted());

        ProcessOutput zeroTail = new ProcessOutput(new ByteArrayInputStream(data), new ByteArrayInputStream(new byte[0]),
                Duration.ofDays(200_000), log(), log(), 16, 0).finish(UnaryOperator.identity());
        assertArrayEquals(Arrays.copyOfRange(data, 0, 16), zeroTail.stdout().head());
        assertEquals(0, zeroTail.stdout().tail().length);
        assertEquals(data.length - 16, zeroTail.stdout().omitted());

        ProcessOutput bothZero = new ProcessOutput(new ByteArrayInputStream(data), new ByteArrayInputStream(new byte[0]),
                Duration.ofDays(200_000), log(), log(), 0, 0).finish(UnaryOperator.identity());
        assertEquals(0, bothZero.stdout().head().length);
        assertEquals(0, bothZero.stdout().tail().length);
        assertEquals(data.length, bothZero.stdout().omitted());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0862")
    void capThrowingDuringDrainStillReleasesPumps() throws Exception {
        FullPipe full = new FullPipe();
        ProcessOutput output = new ProcessOutput(full, new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(1), log(), log(), 64, 64);
        assertThrows(IllegalStateException.class, () -> output.finish(_ -> {
            throw new IllegalStateException("cap failed");
        }));
        ChildPrograms.awaitCondition(full::closed, "pumps released even when cap throws");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0863")
    void rejectsInvalidConstructorArguments() throws IOException {
        InputStream empty = new ByteArrayInputStream(new byte[0]);
        LogFile outLog = log();
        LogFile errLog = log();
        try (outLog; errLog) {
            assertThrows(NullPointerException.class, () -> ProcessOutput.of(nullValue(), Duration.ZERO, outLog, errLog, 0, 0));
            assertThrows(IllegalArgumentException.class, () -> new ProcessOutput(empty, empty, Duration.ofMillis(-1), outLog, errLog, 0, 0));
            assertThrows(IllegalArgumentException.class, () -> new ProcessOutput(empty, empty, Duration.ZERO, outLog, errLog, -1, 0));
            assertThrows(IllegalArgumentException.class, () -> new ProcessOutput(empty, empty, Duration.ZERO, outLog, errLog, 0, -1));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0358")
    void aReadThatFailsIsToldWithWhatWasKept() throws IOException {
        InputStream unreadable = new InputStream() {
            @Override
            public int available() throws IOException {
                throw new IOException("the pipe cannot be read");
            }

            @Override
            public int read() throws IOException {
                throw new IOException("the pipe cannot be read");
            }
        };

        ProcessOutput output = output(unreadable, new ByteArrayInputStream(new byte[0]), Duration.ofSeconds(30)).finish(UnaryOperator.identity());

        assertEquals("the pipe cannot be read", Objects.requireNonNull(output.stdout().readFailure()).getMessage());
        assertNull(output.stderr().readFailure());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0359")
    void aSecondReaderThatCannotBeStartedClosesBothStreamsAndBothFiles() throws IOException {
        AtomicInteger asked = new AtomicInteger();
        ThreadFactory second = task -> {
            if (asked.incrementAndGet() > 1) {
                throw new OutOfMemoryError("no thread");
            }
            return Thread.ofVirtual().unstarted(task);
        };
        AtomicInteger closed = new AtomicInteger();
        InputStream first = new ByteArrayInputStream(new byte[0]) {
            @Override
            public void close() {
                closed.incrementAndGet();
            }
        };
        InputStream other = new ByteArrayInputStream(new byte[0]) {
            @Override
            public void close() {
                closed.incrementAndGet();
            }
        };
        try (LogFile outLog = log(); LogFile errLog = log()) {
            assertThrows(OutOfMemoryError.class, () -> new ProcessOutput(second, first, other, Duration.ofSeconds(30), outLog, errLog, HEAD_BYTES, TAIL_BYTES));

            assertEquals(2, closed.get());
            outLog.write(new byte[1], 1);
            errLog.write(new byte[1], 1);
            assertTrue(outLog.truncated(), "a closed file takes nothing");
            assertTrue(errLog.truncated());
        }
    }
}
