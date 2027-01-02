// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystemException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/**
 * What tells one plain regular file from another one, and from a later state of itself: its identity ({@link PathGuards.FileKeys}), the times of its creation and last change, and its size.
 * A file that is read more than once, or read after it was checked, is opened through the first look at it ({@link #open}), so a file swapped in between never gives its bytes.
 *
 * @param key the identity of the file
 * @param created when it was created
 * @param modified when it was last changed
 * @param size its size in bytes
 */
public record PlainFile(Object key, FileTime created, FileTime modified, long size) {

    /**
     * Looks at {@code file} without following a link: every folder above it must be a plain folder and the file itself a regular file.
     *
     * @param file the file
     * @param keys what tells one file from another
     * @return what the file is now
     * @throws java.nio.file.NoSuchFileException when there is no file
     * @throws IOException when the file, or a folder above it, is a link, it is no regular file, the host tells no identity of it or it cannot be read
     */
    public static PlainFile inspect(Path file, PathGuards.FileKeys keys) throws IOException {
        Objects.requireNonNull(keys, "keys");
        PathGuards.requireNoLinkAncestors(file);
        BasicFileAttributes attributes = PathGuards.requireNotLink(file);
        if (!attributes.isRegularFile()) {
            throw new FileSystemException(file.toString(), null, "not a regular file");
        }
        Object key = keys.of(file, attributes);
        if (key == null) {
            // without an identity a swapped file would pass for the one that was looked at
            throw new FileSystemException(file.toString(), null, "the file system gives the file no key");
        }
        return new PlainFile(key, attributes.creationTime(), attributes.lastModifiedTime(), attributes.size());
    }

    /**
     * Opens {@code file} for reading without following a link and looks at it again once it is open: a file, or a folder above it, that is not the one of this look is refused.
     *
     * @param file the file that was looked at
     * @param keys what tells one file from another, as given to {@link #inspect}
     * @return the open channel, which the caller closes
     * @throws IOException when the file changed since it was looked at or cannot be opened
     */
    public FileChannel open(Path file, PathGuards.FileKeys keys) throws IOException {
        return checked(FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS), channel -> {
            if (!equals(inspect(file, keys)) || channel.size() != size) {
                throw new FileSystemException(file.toString(), null, "changed since it was checked");
            }
        });
    }

    /** What an open channel has to pass before it is handed out. */
    @FunctionalInterface
    interface Check {

        void require(FileChannel channel) throws IOException;
    }

    /** The channel once it passed {@code check}. It is closed when the check ends any other way, an {@link Error} included, and a failure to close it is suppressed in what stopped the check. */
    static FileChannel checked(FileChannel channel, Check check) throws IOException {
        try (Pending opened = new Pending(channel)) {
            check.require(channel);
            return opened.pass();
        }
    }

    /** An open channel that is still being checked: closed unless it passed. */
    private static final class Pending implements AutoCloseable {

        private final FileChannel channel;
        private boolean passed;

        Pending(FileChannel channel) {
            this.channel = channel;
        }

        FileChannel pass() {
            passed = true;
            return channel;
        }

        @Override
        public void close() throws IOException {
            if (!passed) {
                channel.close();
            }
        }
    }
}
