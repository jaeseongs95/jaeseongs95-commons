// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;

import org.jspecify.annotations.Nullable;

/**
 * The one way to try a lock on a file: the JDK's {@link FileChannel#tryLock()}, which every operating system answers the same way, with one difference of the JDK
 * made the same here. A lock that another process holds is answered by {@code null}; a lock that another channel of this JVM holds is answered by an
 * {@link OverlappingFileLockException}. Both mean that someone else holds it, so both are answered by {@code null}: a caller that waits, refuses or goes on has one question to ask.
 */
public final class FileLocks {
    private static final System.Logger LOG = System.getLogger(FileLocks.class.getName());

    private FileLocks() {
    }

    /**
     * Attempts to acquire an exclusive lock on the whole file without blocking.
     *
     * @param channel the open file channel to lock
     * @return the lock of the whole file, or {@code null} when another process or another channel of this JVM holds it
     * @throws IOException when the lock cannot be tried (the channel is closed, the file system has no lock)
     */
    public static @Nullable FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (OverlappingFileLockException heldInThisJvm) {
            LOG.log(System.Logger.Level.DEBUG, "The lock is held by another channel of this JVM", heldInThisJvm);
            return null;
        }
    }
}
