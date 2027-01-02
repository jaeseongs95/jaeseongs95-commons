// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.Closeable;
import java.io.IOException;
import java.io.Serial;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;

/**
 * Exclusive locks of whole files, between programs and between the threads of this one. Both ways take the same operating system lock of the whole file, so a program that tries and one
 * that waits exclude each other.
 *
 * <p>{@link #tryLock(FileChannel)} asks once. {@link #lock(Path, Duration)} waits without polling for another process and for a thread that waits here too. Another process: the lock is asked for on an {@link AsynchronousFileChannel}, whose
 * request the operating system answers when the lock is free, and which closing the channel cancels on every platform (a blocking {@code FileChannel.lock()} cannot have a limit). Another
 * thread of this process: the operating system lock belongs to the whole process, so a second lock of the same file in one process would be refused at once instead of waiting; a
 * semaphore of the file, taken first and within the same limit, makes the threads of one process wait their turn. The semaphore is found by the real path of the file, so two names of one
 * file share one turn, and it is kept only while a thread holds or waits for it.
 *
 * <p>A channel of this process that locked the file by itself ({@link #tryLock(FileChannel)}, or {@link FileChannel#lock()}) has no turn here and announces nothing when it lets go, so
 * that one case is asked again after short pauses until the limit.
 */
public final class FileLocks {

    private static final Map<Path, Turn> IN_PROCESS = new ConcurrentHashMap<>();
    private static final Duration LONGEST = Duration.ofNanos(Long.MAX_VALUE);
    private static final long FIRST_PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(1);
    private static final long LONGEST_PAUSE_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    private FileLocks() {
    }

    /** The turn of one file within this process, and how many threads hold or wait for it; changed only inside the map. */
    private static final class Turn {
        private final Semaphore semaphore = new Semaphore(1);
        private int users;
    }

    /** The lock of one file and the channel it was taken on, both held until {@link #close}. */
    public static final class Held implements Closeable {
        private final AsynchronousFileChannel channel;
        private final FileLock lock;
        private final Path key;
        private final Turn turn;
        private boolean released;

        private Held(AsynchronousFileChannel channel, FileLock lock, Path key, Turn turn) {
            this.channel = channel;
            this.lock = lock;
            this.key = key;
            this.turn = turn;
        }

        /**
         * Returns the lock of the operating system.
         *
         * @return the lock
         */
        public FileLock lock() {
            return lock;
        }

        @Override
        public synchronized void close() throws IOException {
            if (released) {
                return;
            }
            released = true;
            try {
                channel.close();
            } finally {
                release(key, turn);
            }
        }
    }

    /** What a lock that is being taken has so far; all of it is given back when the lock is not reached, whatever stopped it. */
    private static final class Taking implements Closeable {
        private final Path key;
        private final Turn turn;
        private boolean ours;
        private @Nullable AsynchronousFileChannel channel;
        private boolean held;

        Taking(Path key) {
            this.key = key;
            this.turn = enter(key);
        }

        Held hold(AsynchronousFileChannel locked, FileLock lock) {
            Held result = new Held(locked, lock, key, turn);
            held = true;
            return result;
        }

        @Override
        public void close() throws IOException {
            if (held) {
                return;
            }
            try {
                if (channel != null) {
                    channel.close();
                }
            } finally {
                if (ours) {
                    release(key, turn);
                } else {
                    leave(key);
                }
            }
        }
    }

    /** The limit of a wait ran out while another program or thread kept the lock. */
    public static final class Busy extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * A wait for {@code file} that outlived {@code limit}.
         *
         * @param file the lock file
         * @param limit the limit of the wait
         */
        public Busy(Path file, Duration limit) {
            super("the lock " + file + " was held by another program or thread for more than " + millisOf(limit) + " ms");
        }

        private static long millisOf(Duration limit) {
            return limit.compareTo(Duration.ofMillis(Long.MAX_VALUE)) >= 0 ? Long.MAX_VALUE : limit.toMillis();
        }
    }

    /**
     * Attempts to acquire an exclusive lock on the whole file without blocking. A lock that another process holds is answered by the JDK with {@code null}, a lock that another channel of
     * this JVM holds with an {@link OverlappingFileLockException}; both are answered with {@code null} here.
     *
     * @param channel the open file channel to lock
     * @return the lock of the whole file, or {@code null} when another process or another channel of this JVM holds it
     * @throws IOException when the lock cannot be tried (the channel is closed, the file system has no lock)
     */
    public static @Nullable FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (OverlappingFileLockException heldInThisJvm) {
            System.getLogger(FileLocks.class.getName()).log(System.Logger.Level.DEBUG, "The lock is held by another channel of this JVM", heldInThisJvm);
            return null;
        }
    }

    /**
     * Returns the exclusive lock of the lock file {@code file}, which must exist (the caller that creates it makes its protection) and is never a link, once it is free. A limit that is
     * already spent (zero or negative) does not wait; a limit beyond what the clock can count waits as long as it can count.
     *
     * @param file the lock file
     * @param limit how long to wait
     * @return the held lock
     * @throws Busy when {@code limit} passes first
     * @throws IOException when the file cannot be opened or locked, or the thread is interrupted (its interrupt status is kept)
     */
    public static Held lock(Path file, Duration limit) throws IOException {
        Objects.requireNonNull(limit, "limit");
        long started = System.nanoTime();
        long limitNanos = nanosOf(limit);
        Path key = realName(file);
        try (Taking taking = new Taking(key)) {
            taking.ours = acquire(taking.turn, key, remaining(started, limitNanos));
            if (!taking.ours) {
                throw new Busy(key, limit);
            }
            AsynchronousFileChannel channel = AsynchronousFileChannel.open(key, StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            taking.channel = channel;
            return taking.hold(channel, processLock(key, channel, limit, started, limitNanos));
        }
    }

    private static boolean acquire(Turn turn, Path key, long remainingNanos) throws IOException {
        try {
            return turn.semaphore.tryAcquire(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for the lock " + key, interrupted);
        }
    }

    private static long nanosOf(Duration limit) {
        if (limit.isNegative()) {
            return 0;
        }
        return limit.compareTo(LONGEST) >= 0 ? Long.MAX_VALUE : limit.toNanos();
    }

    /** The name of {@code file} with the links of its folders resolved and its own name as the file system spells it, the file itself not followed. */
    private static Path realName(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Path folder = absolute.getParent();
        Path named = folder == null ? absolute : folder.toRealPath().resolve(absolute.getFileName());
        return named.toRealPath(LinkOption.NOFOLLOW_LINKS);
    }

    private static long remaining(long started, long limitNanos) {
        return Math.max(0, limitNanos - (System.nanoTime() - started));
    }

    private static Turn enter(Path key) {
        return IN_PROCESS.compute(key, (ignored, known) -> {
            Turn turn = known == null ? new Turn() : known;
            turn.users++;
            return turn;
        });
    }

    private static void leave(Path key) {
        IN_PROCESS.computeIfPresent(key, (ignored, turn) -> --turn.users == 0 ? null : turn);
    }

    private static void release(Path key, Turn turn) {
        turn.semaphore.release();
        leave(key);
    }

    /** Whether a thread of this process holds or waits for the lock of {@code file}, which must exist. */
    static boolean hasTurn(Path file) throws IOException {
        return IN_PROCESS.containsKey(realName(file));
    }

    /** Whether a thread of this process waits for its turn at the lock of {@code file}, which must exist. */
    static boolean hasWaiter(Path file) throws IOException {
        Turn turn = IN_PROCESS.get(realName(file));
        return turn != null && turn.semaphore.hasQueuedThreads();
    }

    /** Asks for the lock, again while another channel of this process has it; the answer of the operating system comes through the future. */
    private static Future<FileLock> request(Path key, AsynchronousFileChannel channel, Duration limit, long started, long limitNanos) throws IOException, InterruptedException {
        long pause = FIRST_PAUSE_NANOS;
        while (true) {
            try {
                return channel.lock();
            } catch (OverlappingFileLockException heldInThisJvm) {
                long left = remaining(started, limitNanos);
                if (left == 0) {
                    Busy busy = new Busy(key, limit);
                    busy.initCause(heldInThisJvm);
                    throw busy;
                }
                TimeUnit.NANOSECONDS.sleep(Math.min(pause, left));
                pause = Math.min(pause * 2, LONGEST_PAUSE_NANOS);
            }
        }
    }

    /** Asks the operating system for the lock; a failure leaves the channel open for the caller to close. */
    private static FileLock processLock(Path key, AsynchronousFileChannel channel, Duration limit, long started, long limitNanos) throws IOException {
        try {
            return request(key, channel, limit, started, limitNanos).get(remaining(started, limitNanos), TimeUnit.NANOSECONDS);
        } catch (TimeoutException outOfTime) {
            throw new Busy(key, limit);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for the lock " + key, interrupted);
        } catch (ExecutionException failed) {
            throw unwrap(failed.getCause(), key, limit);
        }
    }

    private static IOException unwrap(Throwable cause, Path key, Duration limit) {
        return switch (cause) {
            case AsynchronousCloseException _ -> new Busy(key, limit);
            case IOException io -> io;
            case RuntimeException runtime -> throw runtime;
            case Error error -> throw error;
            default -> new IOException(cause);
        };
    }
}
