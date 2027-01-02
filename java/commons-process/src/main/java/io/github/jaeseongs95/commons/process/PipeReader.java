// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import org.jspecify.annotations.Nullable;

/**
 * One thread that reads one pipe of a child process to a {@link Sink} without ever making a read that can wait.
 *
 * <p>A pipe has an end of stream only when every process that has it open has closed it, and a process the command started and detached from it can hold it open for as long as
 * it lives, writing nothing. A read of such a pipe does not return, and nothing wakes it: the JDK does not interrupt a reader that is blocked in a read of a pipe when the stream
 * is closed from another thread (on Linux the read goes on holding the pipe). The reader would stay parked for as long as the detached process lives, and on Linux it would hold
 * the monitor of the stream that the JDK's process reaper thread needs when the command ends.
 *
 * <p>So a reader reads only what {@link InputStream#available()} says is in the pipe now, and parks briefly when there is nothing. It is ended by saying so, in two steps:
 * {@link #drain()} lets it take what is in the pipe and end at the first moment there is nothing more (the bytes of a command that ended were written before it ended, so they are
 * in the pipe), and {@link #release()} ends it without taking more, for a pipe that a process that still writes keeps from being empty. A reader that ends closes its stream (a
 * process that still writes to it gets a broken pipe from the operating system).
 */
final class PipeReader implements Runnable {
    /** Takes the bytes read from the pipe, on the reader's thread. */
    @FunctionalInterface
    interface Sink {
        void accept(byte[] data, int length);
    }

    /** What has been asked of the reader so far; each step includes the one before. */
    private enum Phase {
        /** The command runs: the reader takes what comes and waits when there is nothing. */
        READING,
        /** The command has ended: the reader takes what is in the pipe and ends when it finds nothing more. */
        DRAINING,
        /** The time is over: the reader ends without taking more. */
        RELEASED
    }

    private static final int READ_SIZE = 8192;
    /**
     * How long a reader parks when the pipe has nothing in it: it starts short and doubles for as long as the pipe stays empty. A writer waits for the reader whenever the pipe is
     * full, and where pipes are small (a few kilobytes on Windows) one long pause for each filling would hold a large output to less than a megabyte a second. Parking holds no
     * resource, and {@link #drain()} and {@link #release()} wake the reader.
     */
    private static final long FIRST_PAUSE_NANOS = TimeUnit.MICROSECONDS.toNanos(50);
    private static final long LONGEST_PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(5);

    private final InputStream source;
    private final Sink sink;
    private final Runnable whenDone;
    private final Thread thread;
    private final CompletableFuture<@Nullable Void> ended = new CompletableFuture<>();
    private volatile Phase phase = Phase.READING;
    private volatile @Nullable IOException failure;

    /**
     * @param whenDone run on the reader's thread after the source was closed (a log file, which is closed after the pipe so that a slow close never delays breaking it)
     */
    PipeReader(ThreadFactory factory, String name, InputStream source, Sink sink, Runnable whenDone) {
        this.source = source;
        this.sink = sink;
        this.whenDone = whenDone;
        this.thread = factory.newThread(this);
        this.thread.setName(name);
    }

    void start() {
        thread.start();
    }

    /** Lets the reader take what is in the pipe and end when it finds nothing more. */
    void drain() {
        advance(Phase.DRAINING);
    }

    /** Ends the reader without taking more from the pipe. */
    void release() {
        advance(Phase.RELEASED);
    }

    private void advance(Phase to) {
        if (to.compareTo(phase) > 0) {
            phase = to;
        }
        LockSupport.unpark(thread);
    }

    /** Closes the pipe and runs {@code whenDone} for a reader that was never started; does nothing to one that was. */
    void discardUnstarted() {
        if (thread.getState() != Thread.State.NEW) {
            return;
        }
        try {
            source.close();
        } catch (IOException notClosed) {
            failure = notClosed;
        } finally {
            whenDone.run();
            ended.complete(null);
        }
    }

    /** Completes when the reader has left the pipe, closed it and run {@code whenDone}. */
    CompletableFuture<@Nullable Void> ended() {
        return ended;
    }

    /** The failure that stopped the reading before the end of the output (of the pipe or of the sink, whatever it threw), or null: the bytes the sink took are then not all of it. */
    @Nullable IOException failure() {
        return failure;
    }

    /** Waits, at most {@code limit}, until every reader ended; an interrupt does not end the wait and stays set. */
    static void await(Duration limit, PipeReader... readers) {
        CompletableFuture<?>[] ends = new CompletableFuture<?>[readers.length];
        for (int i = 0; i < readers.length; i++) {
            ends[i] = readers[i].ended;
        }
        CompletableFuture.allOf(ends).completeOnTimeout(null, TimeUnit.NANOSECONDS.convert(limit), TimeUnit.NANOSECONDS).join();
    }

    @Override
    public void run() {
        byte[] buffer = new byte[READ_SIZE];
        try (InputStream in = source) {
            boolean more = true;
            long pause = FIRST_PAUSE_NANOS;
            while (more) {
                // The phase is read before the pipe is looked at: when the reader was told that the command ended, what the command wrote is in the pipe by now.
                Phase seen = phase;
                if (seen == Phase.RELEASED) {
                    break;
                }
                int ready = in.available();
                if (ready > 0) {
                    pause = FIRST_PAUSE_NANOS;
                    int read = in.read(buffer, 0, Math.min(ready, buffer.length));
                    more = read >= 0 && phase != Phase.RELEASED;
                    if (more) {
                        sink.accept(buffer, read);
                    }
                } else if (seen == Phase.READING) {
                    LockSupport.parkNanos(pause);
                    pause = Math.min(pause * 2, LONGEST_PAUSE_NANOS);
                } else {
                    more = false;
                }
            }
        } catch (IOException unreadable) {
            failure = unreadable;
        } catch (RuntimeException broken) {
            failure = new IOException("The output could not be read to its end", broken);
        } catch (Error broken) {
            failure = new IOException("The output could not be read to its end", broken);
            throw broken;
        } finally {
            try {
                whenDone.run();
            } finally {
                ended.complete(null);
            }
        }
    }
}
