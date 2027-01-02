// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.Serial;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;

/**
 * Whether one operating system process still lives, through the JDK's {@link ProcessHandle} alone: no child process, no PowerShell and
 * no read of the operating system's own files, so the same code runs on every OS the JVM does (JVMS 1.2: the JVM is "responsible for its hardware- and
 * operating system-independence").
 *
 * <p>The JDK says of a process id that "the time between when a process terminates and the process id is reused for a new process is unpredictable"
 * and advises: "When using ProcessHandles avoid assumptions about the liveness or identity of the underlying process". So this class never asks a
 * process id again. It takes one handle when it binds, which names the process by its id and its start time. That handle's {@link ProcessHandle#onExit()} is the signal that the process
 * ended: the future is "completed regardless of the exit status" of the process that handle was made for. The future is completed a moment after the process ended, so whoever asks
 * in between is answered by the handle's {@link ProcessHandle#isAlive()}. What is checked at the one moment of binding is the process's start time
 * ({@link ProcessHandle.Info#startInstant()}) against the time the caller reports, which refuses a process id that a later process already took.
 *
 * <p>Ceiling: the JDK keeps one small reaper thread per watched process until that process ends. Threads are not processes;
 * batch waiting is the path if thousands of watched processes per machine ever exist. The behavior for a process that is a zombie
 * (ended but not yet reaped by its parent) is the JDK's and is measured on a real Linux system.
 */
public final class ProcessWatch implements AutoCloseable {
    /** The default start-time comparison tolerance: platforms report start times to a precision of up to a second. */
    private static final Duration START_TOLERANCE = Duration.ofSeconds(2);

    /** Binding failed with a fixed reason. */
    public static final class BindFailed extends Exception {
        @Serial
        private static final long serialVersionUID = 1L;

        /** Why {@link ProcessWatch#bind(long, long, Runnable)} refused to bind the process. */
        public enum Reason {
            /** No live process with the requested id was found. */
            PROCESS_GONE,
            /** The operating system or runtime refused to expose the process or its start time. */
            WATCH_DENIED,
            /** The process under the requested id started after the caller's liveness bound, indicating id reuse. */
            BORN_AFTER_BOUND
        }

        /** Why binding the process failed. */
        private final Reason reason;

        BindFailed(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }

        /** The system refused to say anything about the process. */
        BindFailed(SecurityException refusal) {
            super(Reason.WATCH_DENIED.name(), refusal);
            this.reason = Reason.WATCH_DENIED;
        }

        /**
         * Returns why binding the process failed.
         *
         * @return the structured {@link Reason}
         */
        public Reason reason() {
            return reason;
        }
    }

    private final String startToken;
    private final Instant startedAt;
    private final Duration startTolerance;
    private final ProcessHandle handle;
    private final CompletableFuture<ProcessHandle> exit;
    private final CompletableFuture<Void> callback;
    private final AtomicBoolean closed;

    private ProcessWatch(Instant startedAt, Duration startTolerance, ProcessHandle handle, CompletableFuture<ProcessHandle> exit,
            CompletableFuture<Void> callback, AtomicBoolean closed) {
        this.startedAt = startedAt;
        this.startToken = startedAt.toString();
        this.startTolerance = startTolerance;
        this.handle = handle;
        this.exit = exit;
        this.callback = callback;
        this.closed = closed;
    }

    /**
     * Returns the token storing this birth's start time (ISO-8601 in UTC). Compare stored tokens with {@link #sameBirth(String)}, not {@code equals}.
     *
     * @return the ISO-8601 UTC start timestamp token
     */
    public String startToken() {
        return startToken;
    }

    /**
     * Binds the process with this PID using the default start-time tolerance (2 seconds), which must have been born by {@code aliveAtMs}: a later birth took the PID after
     * the original process ended. {@code onExit} wakes the caller when the process ends unless this watch is closed first; {@link #hasEnded()} reports the current state.
     *
     * @param pid the operating system process id to watch (must not be the current process)
     * @param aliveAtMs an epoch millisecond timestamp at which the expected process was known to be alive
     * @param onExit callback invoked when the process exits unless this watch is closed first
     * @return a watch bound to the process handle
     * @throws BindFailed when the process is gone, cannot be inspected, or started after {@code aliveAtMs} beyond tolerance
     * @throws IllegalArgumentException when {@code pid} is the current process's id
     * @throws NullPointerException when {@code onExit} is {@code null}
     */
    public static ProcessWatch bind(long pid, long aliveAtMs, Runnable onExit) throws BindFailed {
        return bind(pid, aliveAtMs, START_TOLERANCE, onExit);
    }

    /**
     * Binds the process with this PID using an explicit start-time tolerance, which must have been born by {@code aliveAtMs}: a later birth took the PID after
     * the original process ended. {@code onExit} wakes the caller when the process ends unless this watch is closed first; {@link #hasEnded()} reports the current state.
     *
     * @param pid the operating system process id to watch (must not be the current process)
     * @param aliveAtMs an epoch millisecond timestamp at which the expected process was known to be alive
     * @param startTolerance non-negative tolerance applied when comparing start times in {@code bind} and {@link #sameBirth(String)}
     * @param onExit callback invoked when the process exits unless this watch is closed first
     * @return a watch bound to the process handle
     * @throws BindFailed when the process is gone, cannot be inspected, or started after {@code aliveAtMs} beyond {@code startTolerance}
     * @throws IllegalArgumentException when {@code pid} is the current process's id or {@code startTolerance} is negative
     * @throws NullPointerException when {@code startTolerance} or {@code onExit} is {@code null}
     */
    public static ProcessWatch bind(long pid, long aliveAtMs, Duration startTolerance, Runnable onExit) throws BindFailed {
        Objects.requireNonNull(startTolerance, "startTolerance");
        if (startTolerance.isNegative()) {
            throw new IllegalArgumentException("startTolerance must not be negative: " + startTolerance);
        }
        Objects.requireNonNull(onExit, "onExit");
        if (pid == ProcessHandle.current().pid()) {
            throw new IllegalArgumentException("Cannot watch the current process: " + pid);
        }
        Optional<ProcessHandle> found;
        try {
            found = ProcessHandle.of(pid);
        } catch (SecurityException cause) {
            throw new BindFailed(cause);
        }
        ProcessHandle handle = found.orElseThrow(() -> new BindFailed(BindFailed.Reason.PROCESS_GONE));
        Optional<Instant> born = handle.info().startInstant();
        if (born.isEmpty()) {
            // The JDK gives no start time of a process it may not inspect; a process that left between the lookup and here gives none either.
            throw new BindFailed(handle.isAlive() ? BindFailed.Reason.WATCH_DENIED : BindFailed.Reason.PROCESS_GONE);
        }
        if (Duration.between(Instant.ofEpochMilli(aliveAtMs), born.get()).compareTo(startTolerance) > 0) {
            throw new BindFailed(BindFailed.Reason.BORN_AFTER_BOUND);
        }
        AtomicBoolean closed = new AtomicBoolean();
        CompletableFuture<ProcessHandle> exit = handle.onExit();
        CompletableFuture<Void> callback = exit.thenRun(() -> {
            if (!closed.get()) {
                onExit.run();
            }
        });
        return new ProcessWatch(born.get(), startTolerance, handle, exit, callback, closed);
    }

    /**
     * Whether a start token stored earlier is the birth this watch bound. The platform reports a start time to a precision of up to a second (on Linux it is a boot time in
     * whole seconds, which the system clock can move, plus the ticks since boot), so the same process read by another JVM, such as this program after a restart, can be a second
     * apart from what the first read stored; the comparison uses the same tolerance passed to {@code bind}, not text equality. A process id that a later process took has a start
     * time later by more than that. A text that is no start time is no birth of this process.
     *
     * @param storedToken an ISO-8601 instant token stored previously, or {@code null}
     * @return {@code true} if {@code storedToken} parses as an instant within tolerance of the watched process's start time
     */
    public boolean sameBirth(@Nullable String storedToken) {
        if (storedToken == null) {
            return false;
        }
        Instant stored;
        try {
            stored = Instant.parse(storedToken);
        } catch (DateTimeParseException notAToken) {
            log().log(System.Logger.Level.TRACE, "A stored start token that is no time", notAToken);
            return false;
        }
        return Duration.between(stored, startedAt).abs().compareTo(startTolerance) <= 0;
    }

    /**
     * Returns whether the watched process has terminated; returns {@code false} while it lives and after {@link #close()}.
     *
     * @return {@code true} once the watched process has ended and this watch has not been closed
     */
    public boolean hasEnded() {
        if (closed.get()) {
            return false;
        }
        return exit.isDone() || !handle.isAlive();
    }

    /** Stops watching the process and suppresses any pending exit callback. */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            callback.cancel(false);
            exit.cancel(false);
        }
    }

    private static System.Logger log() {
        return System.getLogger(ProcessWatch.class.getName());
    }
}
