// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.Serial;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * Whether one host process still lives, through the JDK's {@link ProcessHandle} alone: no child process, no PowerShell and
 * no read of the operating system's own files, so the same code runs on every OS the JVM does (JVMS 1.2: the JVM is "responsible for its hardware- and
 * operating system-independence").
 *
 * <p>The JDK says of a process id that "the time between when a process terminates and the process id is reused for a new process is unpredictable"
 * and advises: "When using ProcessHandles avoid assumptions about the liveness or identity of the underlying process". So this class never asks a
 * process id again. It takes one handle when it binds, which names the process by its id and its start time. That handle's {@link ProcessHandle#onExit()} is the signal that the host
 * ended: the future is "completed regardless of the exit status" of the process that handle was made for. The future is completed a moment after the process ended, so whoever asks
 * in between is answered by the handle's {@link ProcessHandle#isAlive()}. What is checked at the one moment of binding is the host's start time
 * ({@link ProcessHandle.Info#startInstant()}) against the time the caller reports, which refuses a process id that a later process already took.
 *
 * <p>ceiling: the JDK keeps one small reaper thread per watched process until that process ends. Threads are not processes;
 * batch waiting is the path if thousands of watched processes per PC ever exist. The behavior for a host that is a zombie
 * (ended but not yet reaped by its parent) is the JDK's and is measured on a real Linux host.
 */
public final class ProcessWatch {
    private static final System.Logger LOG = System.getLogger(ProcessWatch.class.getName());
    public static final String PROCESS_ENDED = "HOST_PROCESS_ENDED";
    public static final String IDENTITY_CHANGED = "HOST_IDENTITY_CHANGED";
    /** The platform reports a start time to a precision of up to a second, so a host that started at the same moment as the report is not refused for it. */
    private static final long START_TOLERANCE_MS = 2_000;

    /** Binding failed with a fixed reason. */
    public static final class BindFailed extends Exception {
        private static final String DENIED = "HOST_WATCH_DENIED";
        @Serial
        private static final long serialVersionUID = 1L;
        @Getter
        private final String reason;

        BindFailed(String reason) {
            super(reason);
            this.reason = reason;
        }

        /** The system refused to say anything about the process. */
        BindFailed(SecurityException refusal) {
            super(DENIED, refusal);
            this.reason = DENIED;
        }
    }

    /** The token a caller stores as this birth's start: the process's start time, ISO-8601 in UTC. A stored token is compared with {@link #sameBirth}, not with {@code equals}. */
    @Getter
    private final String startToken;
    private final ProcessHandle handle;
    private final CompletableFuture<ProcessHandle> exit;

    private ProcessWatch(String startToken, ProcessHandle handle, CompletableFuture<ProcessHandle> exit) {
        this.startToken = startToken;
        this.handle = handle;
        this.exit = exit;
    }

    /**
     * Binds the process with this PID, which must have been born by {@code aliveAtMs}: a later birth took the PID after
     * the host ended. {@code onExit} only wakes the caller; the caller reads {@link #endReason()}.
     */
    public static ProcessWatch bind(long pid, long aliveAtMs, Runnable onExit) throws BindFailed {
        Optional<ProcessHandle> found;
        try {
            found = ProcessHandle.of(pid);
        } catch (SecurityException cause) {
            throw new BindFailed(cause);
        }
        ProcessHandle handle = found.orElseThrow(() -> new BindFailed("HOST_PROCESS_GONE"));
        Optional<Instant> born = handle.info().startInstant();
        if (born.isEmpty()) {
            // The JDK gives no start time of a process it may not inspect; a process that left between the lookup and here gives none either.
            throw new BindFailed(handle.isAlive() ? BindFailed.DENIED : "HOST_PROCESS_GONE");
        }
        if (born.get().toEpochMilli() > aliveAtMs + START_TOLERANCE_MS) {
            throw new BindFailed("HOST_BORN_AFTER_BOUND");
        }
        CompletableFuture<ProcessHandle> exit = handle.onExit();
        exit.thenRun(onExit);
        return new ProcessWatch(born.get().toString(), handle, exit);
    }

    /**
     * Whether a start token stored earlier is the birth this watch bound. The platform reports a start time to a precision of up to a second (on Linux it is a boot time in
     * whole seconds, which the system clock can move, plus the ticks since boot), so the same process read by another JVM, such as this program after a restart, can be a second
     * apart from what the first read stored; the comparison has the tolerance {@link #bind} has, not the equality of two texts. A process id that a later process took has a start
     * time later by more than that. A text that is no start time is no birth of this host.
     */
    public boolean sameBirth(@Nullable String storedToken) {
        if (storedToken == null) {
            return false;
        }
        Instant stored;
        try {
            stored = Instant.parse(storedToken);
        } catch (DateTimeParseException notAToken) {
            LOG.log(System.Logger.Level.TRACE, "A stored start token that is no time", notAToken);
            return false;
        }
        return Math.abs(Duration.between(stored, Instant.parse(startToken)).toMillis()) <= START_TOLERANCE_MS;
    }

    /** The reason the host is gone, or empty while it lives and after the watch was closed. */
    public Optional<String> endReason() {
        if (exit.isCancelled()) {
            return Optional.empty();
        }
        return exit.isDone() || !handle.isAlive() ? Optional.of(PROCESS_ENDED) : Optional.empty();
    }

    public void close() {
        exit.cancel(false);
    }
}
