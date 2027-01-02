// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * A started process of a test, with no process of the system behind it: what it writes, whether it has ended, how its wait fails and what it has started are the test's.
 */
final class FakeChild extends Process {
    /** The handle of a fake: alive until it is killed (or {@link #finish()}ed), unless it is stubborn. */
    static final class Handle implements ProcessHandle {
        private final long pid;
        private final @Nullable Instant start;
        private final CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
        final List<Handle> below = new ArrayList<>();
        @Nullable Handle parent;
        boolean stubborn;
        @Nullable RuntimeException killFailure;
        int requests;

        Handle(long pid, @Nullable Instant start) {
            this.pid = pid;
            this.start = start;
        }

        void finish() {
            exit.complete(this);
        }

        @Override
        public long pid() {
            return pid;
        }

        @Override
        public Optional<ProcessHandle> parent() {
            return Optional.ofNullable(parent);
        }

        @Override
        public Stream<ProcessHandle> children() {
            return descendants();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return below.stream().filter(Handle::isAlive).map(ProcessHandle.class::cast);
        }

        @Override
        public Info info() {
            return new StartedAt(start);
        }

        @Override
        public CompletableFuture<ProcessHandle> onExit() {
            return exit;
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public boolean destroy() {
            return destroyForcibly();
        }

        @Override
        public boolean destroyForcibly() {
            requests++;
            if (killFailure != null) {
                throw killFailure;
            }
            if (!stubborn) {
                finish();
            }
            return true;
        }

        @Override
        public boolean isAlive() {
            return !exit.isDone();
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Long.compare(pid, other.pid());
        }
    }

    final Handle handle;
    InputStream stdout = new ByteArrayInputStream(new byte[0]);
    final InputStream stderr = new ByteArrayInputStream(new byte[0]);
    OutputStream stdin = OutputStream.nullOutputStream();
    /** Thrown by the next wait, once: a {@link RuntimeException} or an {@link Error}. */
    @Nullable Throwable waitFailure;

    FakeChild(Handle handle) {
        this.handle = handle;
    }

    @Override
    public OutputStream getOutputStream() {
        return stdin;
    }

    @Override
    public InputStream getInputStream() {
        return stdout;
    }

    @Override
    public InputStream getErrorStream() {
        return stderr;
    }

    @Override
    public boolean waitFor(long timeout, TimeUnit unit) {
        Throwable failure = waitFailure;
        waitFailure = null;
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException unchecked) {
            throw unchecked;
        }
        return !handle.isAlive();
    }

    @Override
    public int waitFor() {
        return exitValue();
    }

    @Override
    public int exitValue() {
        if (handle.isAlive()) {
            throw new IllegalThreadStateException("running");
        }
        return 0;
    }

    @Override
    public void destroy() {
        handle.destroy();
    }

    @Override
    public Process destroyForcibly() {
        handle.destroyForcibly();
        return this;
    }

    @Override
    public boolean isAlive() {
        return handle.isAlive();
    }

    @Override
    public ProcessHandle toHandle() {
        return handle;
    }

    @Override
    public long pid() {
        return handle.pid();
    }
}
