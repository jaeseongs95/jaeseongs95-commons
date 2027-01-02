// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;

/**
 * The stdout and stderr of a command, read from its pipes: one virtual thread per stream reads every byte of it. Each byte goes to the stream's {@link LogFile} (up to the file's
 * limit) and the memory keeps up to {@code headBytes} from the start and {@code tailBytes} from the end (what is between is only in the file). A command that
 * writes more is never stopped for it and never blocked on a full pipe: the reader goes on reading, and what the file cannot take is dropped from the file and marked.
 * The pipes of a started process are meant to be read here only, never by a caller that would wait on them without an end.
 *
 * <p>A reader never makes a read that can wait (see {@code PipeReader}), so a process that the command started and left holding the pipes does not keep a thread or a pipe. {@link #finish(UnaryOperator)}
 * ends the readers in two steps: it lets them take what is in the pipes at that point and end at the first moment there is nothing more, and when a process that still writes keeps
 * them from finding the pipe empty it releases them after the grace it was given. A reader that ends closes its stream (a process that still writes to it gets a broken pipe from
 * the operating system) and its log file. {@link #finish(UnaryOperator)} returns after both readers ended, whatever the processes the command left running do. A read that fails
 * stops its stream early and is told in {@link Kept#readFailure()}.
 */
public final class ProcessOutput {
    /**
     * What was kept in memory of one stream.
     *
     * @param head the first bytes kept in memory
     * @param tail the last bytes that did not fit in {@code head}; empty when everything fit in {@code head}
     * @param total how many bytes were read from the pipe
     * @param logTruncated whether the stream's log file did not take all of them
     * @param readFailure the failure that ended the reading before the end of the output, or {@code null}: what was kept is then not the whole output
     */
    public record Kept(byte[] head, byte[] tail, long total, boolean logTruncated, @Nullable IOException readFailure) {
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
            return other instanceof Kept(var thatHead, var thatTail, var thatTotal, var thatLogTruncated, var thatReadFailure) && Arrays.equals(head, thatHead) && Arrays.equals(tail, thatTail)
                    && total == thatTotal && logTruncated == thatLogTruncated && Objects.equals(readFailure, thatReadFailure);
        }
        @Override public int hashCode() {
            int result = Arrays.hashCode(head);
            result = 31 * result + Arrays.hashCode(tail);
            result = 31 * result + Long.hashCode(total);
            result = 31 * result + Objects.hashCode(readFailure);
            return 31 * result + Boolean.hashCode(logTruncated);
        }
        @Override public String toString() {
            return "Kept[headLength=" + head.length + ", tailLength=" + tail.length
                    + ", total=" + total + ", logTruncated=" + logTruncated + ", readFailed=" + (readFailure != null) + "]";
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

    private final Pump stdout;
    private final Pump stderr;
    private final Duration drainGrace;
    private boolean finished;

    /**
     * Starts reading the two streams of a program's output. {@code drainGrace} is how long {@link #finish(UnaryOperator)} waits for a reader that finds more in the pipe, before and
     * after it releases the readers. The files are the readers' from now on: they close them.
     */
    ProcessOutput(InputStream stdout, InputStream stderr, Duration drainGrace, LogFile stdoutLog, LogFile stderrLog, int headBytes, int tailBytes) {
        this(Thread.ofVirtual().factory(), stdout, stderr, drainGrace, stdoutLog, stderrLog, headBytes, tailBytes);
    }

    /** As the other constructor, with the threads that read. A reader that cannot be started closes both streams and both files before the failure is thrown. */
    ProcessOutput(ThreadFactory readers, InputStream stdout, InputStream stderr, Duration drainGrace, LogFile stdoutLog, LogFile stderrLog, int headBytes, int tailBytes) {
        Objects.requireNonNull(readers, "readers");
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
        this.drainGrace = drainGrace;
        boolean started = false;
        Pump first = null;
        Pump second = null;
        try {
            first = new Pump(readers, stdout, stdoutLog, headBytes, tailBytes);
            second = new Pump(readers, stderr, stderrLog, headBytes, tailBytes);
            first.reader.start();
            second.reader.start();
            started = true;
        } finally {
            if (!started) {
                abandon(first, stdout, stdoutLog, drainGrace);
                abandon(second, stderr, stderrLog, drainGrace);
            }
        }
        this.stdout = first;
        this.stderr = second;
    }

    private static void abandon(@Nullable Pump pump, InputStream source, LogFile file, Duration wait) {
        if (pump != null) {
            pump.reader.release();
            pump.reader.discardUnstarted();
            PipeReader.await(wait, pump.reader);
            return;
        }
        try {
            source.close();
        } catch (IOException notClosed) {
            log().log(System.Logger.Level.DEBUG, "An output of a command could not be closed ({0})", notClosed.getClass().getSimpleName());
        } finally {
            file.close();
        }
    }

    private static System.Logger log() {
        return System.getLogger(ProcessOutput.class.getName());
    }

    /**
     * Starts reading the standard output and standard error pipes of {@code process}: the pipes are taken here and nowhere else.
     *
     * @param process the started process whose output pipes are read
     * @param drainGrace maximum time {@link #finish(UnaryOperator)} waits before and after releasing readers; must not be negative
     * @param stdoutLog log file for standard output; closed by this object when reading ends
     * @param stderrLog log file for standard error; closed by this object when reading ends
     * @param headBytes maximum leading bytes kept in memory per stream; must not be negative; {@link Integer#MAX_VALUE} is no limit
     * @param tailBytes maximum trailing bytes kept in memory per stream; must not be negative; {@link Integer#MAX_VALUE} is no limit. What is in neither part is counted by
     *     {@link Kept#omitted()}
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
            stdout.reader.drain();
            stderr.reader.drain();
            awaitEnd(Objects.requireNonNull(cap.apply(drainGrace), "cap returned null"));
        } finally {
            stdout.reader.release();
            stderr.reader.release();
        }
        Duration waitedAfterRelease = Objects.requireNonNull(cap.apply(drainGrace), "cap returned null");
        awaitEnd(waitedAfterRelease);
        if (!stdout.reader.ended().isDone() || !stderr.reader.ended().isDone()) {
            // the time that was waited, which a stopping caller may have cut short of the grace
            log().log(System.Logger.Level.WARNING, "A reader of the output of a command did not end within {0} after it was released.", waitedAfterRelease);
        }
        return this;
    }

    private void awaitEnd(Duration grace) {
        if (grace.isZero() || grace.isNegative()) {
            return;
        }
        PipeReader.await(grace, stdout.reader, stderr.reader);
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

    private static final class Pump {
        private final LogFile log;
        private final int tailBytes;
        private final PipeReader reader;
        private final int headBytes;
        /** The first bytes; it grows with what is read, so a large limit takes no memory of its own. */
        private final ByteArrayOutputStream head = new ByteArrayOutputStream();
        /** The last bytes after the head: grows with what is read up to {@code tailBytes}, and is a ring of that size from then on. */
        private byte[] ring = new byte[0];
        private int ringLength;
        /** Where the next byte goes in the ring. */
        private int ringPosition;
        private long total;

        Pump(ThreadFactory readers, InputStream source, LogFile log, int headBytes, int tailBytes) {
            this.log = log;
            this.headBytes = headBytes;
            this.tailBytes = tailBytes;
            this.reader = new PipeReader(readers, "run-output", source, this::accept, log::close);
        }

        /** Keeps the bytes in memory and in the file. */
        private void accept(byte[] data, int length) {
            log.write(data, length);
            record(data, length);
        }

        private synchronized void record(byte[] data, int length) {
            total += length;
            int intoHead = Math.min(headBytes - head.size(), length);
            head.write(data, 0, intoHead);
            if (length > intoHead) {
                keepTail(data, intoHead, length - intoHead);
            }
        }

        /** Puts {@code length} bytes of {@code data} from {@code offset} at the end of the ring, over the oldest bytes when it is full. */
        private void keepTail(byte[] data, int offset, int length) {
            if (tailBytes == 0) {
                return;
            }
            int needed = (int) Math.min((long) ringLength + length, tailBytes);
            if (needed > ring.length) {
                // not yet a full ring: the bytes are in order from the start, and the next one goes behind them
                ring = Arrays.copyOf(ring, (int) Math.min(tailBytes, Math.max(needed, 2L * ring.length)));
                ringPosition = ringLength;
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
            if (ringLength == 0) {
                tail = new byte[0];
            } else if (ringLength < ring.length) {
                tail = Arrays.copyOf(ring, ringLength);
            } else {
                tail = new byte[ring.length];
                int older = ring.length - ringPosition;
                System.arraycopy(ring, ringPosition, tail, 0, older);
                System.arraycopy(ring, 0, tail, older, ringPosition);
            }
            return new Kept(head.toByteArray(), tail, total, log.truncated(), reader.failure());
        }
    }
}
