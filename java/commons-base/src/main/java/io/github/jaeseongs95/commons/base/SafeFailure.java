// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.Serial;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Logging-only snapshot. Exception text and application details are neither read nor retained; this is never a business exception. */
public final class SafeFailure extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    /** Sanitized snapshot of the original cause, or {@code null} when there is none. */
    private @Nullable SafeFailure capturedCause;

    private SafeFailure(Throwable source) {
        super(source.getClass().getName());
        setStackTrace(source.getStackTrace());
    }

    @Override
    public synchronized @Nullable Throwable getCause() {
        return capturedCause;
    }

    /**
     * Captures a logging-only snapshot of {@code failure}, preserving shared nodes and cycles without retaining any original
     * {@link Throwable} or invoking its message or {@code toString()}.
     *
     * @param failure the failure graph to capture
     * @return the sanitized snapshot of {@code failure}
     * @throws NullPointerException when {@code failure} is {@code null}
     */
    public static SafeFailure capture(Throwable failure) {
        Objects.requireNonNull(failure);
        var snapshots = new IdentityHashMap<Throwable, SafeFailure>();
        var pending = new ArrayDeque<Throwable>();
        snapshots.put(failure, new SafeFailure(failure));
        pending.add(failure);
        while (!pending.isEmpty()) {
            Throwable source = pending.removeFirst();
            SafeFailure snapshot = snapshots.get(source);
            Throwable cause = source.getCause();
            if (cause != null) {
                snapshot.capturedCause = node(cause, snapshots, pending);
            }
            for (Throwable suppressed : source.getSuppressed()) {
                snapshot.addSuppressed(node(suppressed, snapshots, pending));
            }
        }
        return snapshots.get(failure);
    }

    private static SafeFailure node(Throwable source, IdentityHashMap<Throwable, SafeFailure> snapshots, ArrayDeque<Throwable> pending) {
        SafeFailure snapshot = snapshots.get(source);
        if (snapshot == null) {
            snapshot = new SafeFailure(source);
            snapshots.put(source, snapshot);
            pending.addLast(source);
        }
        return snapshot;
    }
}
