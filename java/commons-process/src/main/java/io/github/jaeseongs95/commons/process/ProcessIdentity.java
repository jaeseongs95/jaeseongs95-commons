// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Which operating system process a run is: its process id and the time it started. An id alone is reused by the system after the process ended; the two together name one
 * process, which is what a restarted program compares a record with.
 *
 * @param pid the process id
 * @param startedAt when the process started, as the JVM reports it; {@code null} when the system gives none ({@link #withoutStartTime}), and then the process cannot be told from
 *     another that has the same id
 */
public record ProcessIdentity(long pid, @Nullable Instant startedAt) {
    /**
     * Creates an identity for a process whose start time the system does not give.
     *
     * @param pid the process id
     * @return an identity with {@code startedAt == null}
     */
    public static ProcessIdentity withoutStartTime(long pid) {
        return new ProcessIdentity(pid, null);
    }

    /**
     * The identity of a process.
     *
     * @param process the process
     * @return its id and start, or empty when it is not running any more (a zombie is not running)
     * @throws NullPointerException when {@code process} is null
     */
    public static Optional<ProcessIdentity> of(ProcessHandle process) {
        Instant started = process.info().startInstant().orElse(null);
        return isRunning(process) ? Optional.of(new ProcessIdentity(process.pid(), started)) : Optional.empty();
    }

    /**
     * The process of this identity, when it is still running: alive, no zombie, of the account and started at the time. A process whose account the system does not tell (as Windows
     * does not for an elevated one) passes the account check. A start that is unknown, {@code null} or {@link Instant#EPOCH} as a record may write it, matches only a process whose
     * start is unknown too and whose account is confirmed.
     *
     * @param account the name of the account the process has to run as ({@link ProcessAccount#name()}); with {@code null}, a process whose account is told is refused
     * @param tolerance how far the start the system tells may be from {@link #startedAt()}, not negative
     * @return the process, or empty when no running process has the id or it is another one
     * @throws NullPointerException when {@code tolerance} is null
     * @throws IllegalArgumentException when {@code tolerance} is negative
     */
    public Optional<ProcessHandle> running(@Nullable String account, Duration tolerance) {
        Objects.requireNonNull(tolerance, "tolerance");
        if (tolerance.isNegative()) {
            throw new IllegalArgumentException("The tolerance is not negative: " + tolerance);
        }
        // plain branches: a light client asks this in every call of a running program, and a lambda would make a call site at its start
        Optional<ProcessHandle> found = ProcessHandle.of(pid);
        if (found.isEmpty() || !isRunning(found.orElseThrow())) {
            return Optional.empty();
        }
        ProcessHandle process = found.orElseThrow();
        boolean same = matches(ProcessAccount.nameOf(process).orElse(null), process.info().startInstant().orElse(null), account, tolerance);
        return same ? found : Optional.empty();
    }

    /** The comparison apart from the process, for the facts of one that this account may not be able to look at. */
    boolean matches(@Nullable String actualAccount, @Nullable Instant actualStart, @Nullable String account, Duration tolerance) {
        if (actualAccount != null && !actualAccount.equals(account)) {
            return false;
        }
        Instant recorded = startedAt == null ? Instant.EPOCH : startedAt;
        Instant actual = actualStart == null ? Instant.EPOCH : actualStart;
        if (recorded.equals(Instant.EPOCH) || actual.equals(Instant.EPOCH)) {
            return recorded.equals(actual) && actualAccount != null;
        }
        return Duration.between(recorded, actual).abs().compareTo(tolerance) <= 0;
    }

    private static boolean isRunning(ProcessHandle process) {
        return process.isAlive() && !ProcStat.isZombieOrDead(process.pid(), true);
    }

    /**
     * Whether the identity can tell this process from another that has the same id.
     *
     * @return {@code true} when {@code startedAt} is non-null
     */
    public boolean verifiable() {
        return startedAt != null;
    }
}
