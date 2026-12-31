// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SafeFailure;

/**
 * The stdout and stderr of a command, read from its pipes: one virtual thread per stream reads every byte of it. Each byte goes to the stream's {@link LogFile} (up to the file's
 * limit) and the memory keeps up to {@code headBytes} from the start and {@code tailBytes} from the end (what is between is only in the file). A command that
 * writes more is never stopped for it and never blocked on a full pipe: the reader goes on reading, and what the file cannot take is dropped from the file and marked.
 * The pipes of a started process are meant to be read here only, never by a caller that would wait on them without an end.
 *
 * <p>A pipe has an end of stream only when every process that has it open has closed it, and a process the command started and detached from it can hold it open for as long as
 * it lives, writing nothing. A read of such a pipe does not return, and nothing wakes it: the JDK does not interrupt a reader that is blocked in a read of a pipe when the stream
 * is closed from another thread (on Linux the read goes on holding the pipe). The reader would stay parked for as long as the detached process lives, with its end of the pipe
 * open. On Linux it would also hold the monitor of the stream that the JDK's process reaper thread needs when the command ends, so that thread would stay blocked too: one
 * leaked pair of readers, one blocked reaper thread and two open pipe ends for every such run.
 *
 * <p>So a reader never makes a read that can wait: it reads only what {@link InputStream#available()} says is in the pipe now, and parks briefly (5 ms) when there
 * is nothing. {@link #finish(UnaryOperator)} then ends the readers by saying so, in two steps: it lets them take what is in the pipes at that point and end at the first moment there is
 * nothing more (the bytes of a command that ended were written before it ended, so they are in the pipe). When a process that still writes keeps them from finding the pipe
 * empty it releases them after the grace it was given. A reader that ends closes its stream (a process that still writes to it gets a broken pipe from the operating system) and its
 * log file. {@link #finish(UnaryOperator)} returns after both readers ended: when it returns, no thread of this object is left, and both pipes and both files are closed, whatever the processes
 * the command left running do. What such a process writes in the grace is read like the rest.
 */
public final class ProcessOutput {
    private static final System.Logger LOG = System.getLogger(ProcessOutput.class.getName());
    private static final int READ_SIZE = 8192;
    /** How long a reader parks when the pipe has nothing in it. Parking is a virtual thread waiting; it holds no resource, and {@link #finish(UnaryOperator)} wakes the reader. */
    static final long POLL_MILLIS = 5;
    private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(POLL_MILLIS);

    /**
     * What was kept in memory of one stream.
     *
     * @param head the first bytes kept in memory
     * @param tail the last bytes that did not fit in {@code head}; empty when everything fit in {@code head}
     * @param total how many bytes were read from the pipe
     * @param logTruncated whether the stream's log file did not take all of them
     */
    public record Kept(byte[] head, byte[] tail, long total, boolean logTruncated) {
        /**
         * Validates and defensively copies the kept byte arrays.
         *
         * @throws NullPointerException when {@code head} or {@code tail} is null
         * @throws IllegalArgumentException when {@code total} is negative or smaller than {@code head.length + tail.length}
         */
        public Kept {
            Objects.requireNonNull(head, "head");
            Objects.requireNonNull(tail, "tail");
            if (total < 0 || total < (long) head.length + tail.length) {
                throw new IllegalArgumentException("Inconsistent byte counts: total " + total + ", head " + head.length + ", tail " + tail.length);
            }
            head = head.clone();
            tail = tail.clone();
        }

        /**
         * Returns a defensive copy of the leading bytes kept in memory.
         *
         * @return a copy of {@code head}
         */
        @Override
        public byte[] head() {
            return head.clone();
        }

        /**
         * Returns a defensive copy of the trailing bytes kept in memory.
         *
         * @return a copy of {@code tail}
         */
        @Override
        public byte[] tail() {
            return tail.clone();
        }

        @Override public boolean equals(@Nullable Object other) {
            return other instanceof Kept(var thatHead, var thatTail, var thatTotal, var thatLogTruncated) && Arrays.equals(head, thatHead) && Arrays.equals(tail, thatTail)
                    && total == thatTotal && logTruncated == thatLogTruncated;
        }
        @Override public int hashCode() {
            int result = Arrays.hashCode(head);
            result = 31 * result + Arrays.hashCode(tail);
            result = 31 * result + Long.hashCode(total);
            return 31 * result + Boolean.hashCode(logTruncated);
        }
        @Override public String toString() {
            return "Kept[headLength=" + head.length + ", tailLength=" + tail.length
                    + ", total=" + total + ", logTruncated=" + logTruncated + "]";
        }

        /**
         * How many bytes are in neither {@code head} nor {@code tail}.
         *
         * @return the number of omitted middle bytes
         */
        public long omitted() {
            return total - head.length - tail.length;
        }
    }

    /** What {@link #finish(UnaryOperator)} has asked of a reader so far; each step includes the one before. */
    private enum Phase {
        /** The command runs: the reader takes what comes and waits when there is nothing. */
        READING,
        /** The command has ended: the reader takes what is in the pipe and ends when it finds nothing more. */
        DRAINING,
        /** The grace is over: the reader ends without taking more. */
        RELEASED
    }

    private final Pump stdout;
    private final Pump stderr;
    private final Duration drainGrace;
    private boolean finished;

    /**
     * Starts reading the two streams of a program's output. {@code drainGrace} is how long {@link #finish(UnaryOperator)} waits for a reader that finds more in the pipe, before and
     * after it releases the readers. The files are the readers' from now on: they close them.
     */
    ProcessOutput(InputStream stdout, InputStream stderr, Duration drainGrace, LogFile stdoutLog, LogFile stderrLog, int headBytes, int tailBytes) {
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
        Objects.requireNonNull(drainGrace, "drainGrace");
        Objects.requireNonNull(stdoutLog, "stdoutLog");
        Objects.requireNonNull(stderrLog, "stderrLog");
        if (drainGrace.isNegative()) {
            throw new IllegalArgumentException("Drain grace is not negative: " + drainGrace);
        }
        if (headBytes < 0) {
            throw new IllegalArgumentException("Head byte limit is not negative: " + headBytes);
        }
        if (tailBytes < 0) {
            throw new IllegalArgumentException("Tail byte limit is not negative: " + tailBytes);
        }
        this.stdout = new Pump(stdout, stdoutLog, headBytes, tailBytes);
        this.stderr = new Pump(stderr, stderrLog, headBytes, tailBytes);
        this.drainGrace = drainGrace;
        this.stdout.start();
        this.stderr.start();
    }

    /**
     * Starts reading the standard output and standard error pipes of {@code process}: the pipes are taken here and nowhere else.
     *
     * @param process the started process whose output pipes are read
     * @param drainGrace maximum time {@link #finish(UnaryOperator)} waits before and after releasing readers; must not be negative
     * @param stdoutLog log file for standard output; closed by this object when reading ends
     * @param stderrLog log file for standard error; closed by this object when reading ends
     * @param headBytes maximum leading bytes kept in memory per stream; must not be negative
     * @param tailBytes maximum trailing bytes kept in memory per stream; must not be negative
     * @return a running reader pair bound to {@code process}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code drainGrace}, {@code headBytes}, or {@code tailBytes} is negative
     */
    public static ProcessOutput of(Process process, Duration drainGrace, LogFile stdoutLog, LogFile stderrLog, int headBytes, int tailBytes) {
        Objects.requireNonNull(process, "process");
        return new ProcessOutput(process.getInputStream(), process.getErrorStream(), drainGrace, stdoutLog, stderrLog, headBytes, tailBytes);
    }

    /**
     * Ends the readers and closes both streams and files, as the class description says, and returns when both readers ended. A reader that did not end within the grace after the
     * release is logged and not waited for any longer. The first call does this; a call after it returns at once, so a run that has several ways out can call it on every one of
     * them and wait only once. Each wait is for the grace taken through {@code cap}: a stopping program gives what is left of its deadline here, so that the waits do not go
     * past it. A reader that was not given the time to end is released all the same, and is not waited for.
     *
     * @param cap operator that bounds each wait duration (for example {@link StopDeadline#limit(Duration)})
     * @return {@code this}
     * @throws NullPointerException when {@code cap} or the value it returns is null
     */
    public synchronized ProcessOutput finish(UnaryOperator<Duration> cap) {
        Objects.requireNonNull(cap, "cap");
        if (finished) {
            return this;
        }
        finished = true;
        try {
            stdout.advance(Phase.DRAINING);
            stderr.advance(Phase.DRAINING);
            awaitEnd(Objects.requireNonNull(cap.apply(drainGrace), "cap returned null"));
        } finally {
            stdout.advance(Phase.RELEASED);
            stderr.advance(Phase.RELEASED);
        }
        Duration waitedAfterRelease = Objects.requireNonNull(cap.apply(drainGrace), "cap returned null");
        awaitEnd(waitedAfterRelease);
        if (!stdout.ended.isDone() || !stderr.ended.isDone()) {
            // the time that was waited, which a stopping caller may have cut short of the grace
            LOG.log(System.Logger.Level.WARNING, "A reader of the output of a command did not end within {0} after it was released.", waitedAfterRelease);
        }
        return this;
    }

    private void awaitEnd(Duration grace) {
        if (grace.isZero() || grace.isNegative()) {
            return;
        }
        CompletableFuture.allOf(stdout.ended, stderr.ended).completeOnTimeout(null, TimeUnit.NANOSECONDS.convert(grace), TimeUnit.NANOSECONDS).join();
    }

    /**
     * The part of the standard output read so far.
     *
     * @return snapshot of standard output kept in memory
     */
    public Kept stdout() {
        return stdout.kept();
    }

    /**
     * The part of the standard error read so far.
     *
     * @return snapshot of standard error kept in memory
     */
    public Kept stderr() {
        return stderr.kept();
    }

    private static final class Pump implements Runnable {
        private final InputStream source;
        private final LogFile log;
        private final int tailBytes;
        /** Completes when the reader has left the stream and closed it (at the request of {@link #finish(UnaryOperator)}, or on an error, or at the end of the stream). */
        private final CompletableFuture<@Nullable Void> ended = new CompletableFuture<>();
        private final Thread reader;
        private volatile Phase phase = Phase.READING;
        private final byte[] head;
        private int headLength;
        /** The last bytes after the head, a ring of {@code tailBytes}; made when the first byte past the head is read. */
        private byte @Nullable [] ring;
        private int ringLength;
        /** Where the next byte goes in the ring. */
        private int ringPosition;
        private long total;

        Pump(InputStream source, LogFile log, int headBytes, int tailBytes) {
            this.source = source;
            this.log = log;
            this.head = new byte[headBytes];
            this.tailBytes = tailBytes;
            this.reader = Thread.ofVirtual().name("run-output").unstarted(this);
        }

        void start() {
            reader.start();
        }

        /** Moves the reader to {@code to} (never back) and wakes it. */
        void advance(Phase to) {
            if (to.compareTo(phase) > 0) {
                phase = to;
            }
            LockSupport.unpark(reader);
        }

        @Override
        public void run() {
            byte[] buffer = new byte[READ_SIZE];
            // Close source before log so a slow log file close never delays breaking the child pipe.
            try (log; InputStream in = source) {
                boolean more = true;
                while (more) {
                    // The phase is read before the pipe is looked at: when the reader was told that the command ended, what the command wrote is in the pipe by now.
                    Phase seen = phase;
                    if (seen == Phase.RELEASED) {
                        break;
                    }
                    int ready = in.available();
                    if (ready > 0) {
                        int read = in.read(buffer, 0, Math.min(ready, buffer.length));
                        more = read >= 0 && accept(buffer, read);
                    } else if (seen == Phase.READING) {
                        LockSupport.parkNanos(POLL_NANOS);
                    } else {
                        more = false;
                    }
                }
            } catch (IOException unreadable) {
                LOG.log(System.Logger.Level.DEBUG, "The output of a command run stopped being read.", SafeFailure.capture(unreadable));
            } finally {
                ended.complete(null);
            }
        }

        /** Keeps the bytes in memory and in the file; false once the stream was released. */
        private boolean accept(byte[] data, int length) {
            if (phase == Phase.RELEASED) {
                return false;
            }
            log.write(data, length);
            record(data, length);
            return true;
        }

        private synchronized void record(byte[] data, int length) {
            total += length;
            int intoHead = Math.min(head.length - headLength, length);
            System.arraycopy(data, 0, head, headLength, intoHead);
            headLength += intoHead;
            if (length > intoHead) {
                keepTail(data, intoHead, length - intoHead);
            }
        }

        /** Puts {@code length} bytes of {@code data} from {@code offset} at the end of the ring, over the oldest bytes when it is full. */
        private void keepTail(byte[] data, int offset, int length) {
            if (tailBytes == 0) {
                return;
            }
            if (ring == null) {
                ring = new byte[tailBytes];
            }
            int capacity = ring.length;
            if (length >= capacity) {
                System.arraycopy(data, offset + length - capacity, ring, 0, capacity);
                ringPosition = 0;
                ringLength = capacity;
                return;
            }
            int first = Math.min(length, capacity - ringPosition);
            System.arraycopy(data, offset, ring, ringPosition, first);
            int remain = length - first;
            System.arraycopy(data, offset + first, ring, 0, remain);
            ringPosition = remain > 0 ? remain : (ringPosition + first == capacity ? 0 : ringPosition + first);
            ringLength = ringLength >= capacity - length ? capacity : ringLength + length;
        }

        synchronized Kept kept() {
            byte[] tail;
            if (ring == null || ringLength == 0) {
                tail = new byte[0];
            } else if (ringLength < ring.length) {
                tail = Arrays.copyOf(ring, ringLength);
            } else {
                tail = new byte[ring.length];
                int older = ring.length - ringPosition;
                System.arraycopy(ring, ringPosition, tail, 0, older);
                System.arraycopy(ring, 0, tail, older, ringPosition);
            }
            return new Kept(Arrays.copyOf(head, headLength), tail, total, log.truncated());
        }
    }
}
