// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.time.Instant;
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
     * Whether the identity can tell this process from another that has the same id.
     *
     * @return {@code true} when {@code startedAt} is non-null
     */
    public boolean verifiable() {
        return startedAt != null;
    }
}
