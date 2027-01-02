// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * A folder of small secret records, such as cached credentials, that every program of one account shares. The records are read and written only while a lock of the folder is held
 * ({@link #lock}), which is how programs take turns.
 *
 * <p>The folder, and every record and lock file in it, must belong to the account and be private by the protection. The folder above it and the one above that (for
 * {@code <home>/<program>/<records>}: the home and the folder of the program) are checked by what the volume offers ({@link FileKind}): with ACLs no other ordinary account may
 * change them ({@link TrustedAncestor}); with permission bits the upper one must belong to the account and the lower one be private. The two lower folders are made when they are
 * missing; the upper one must exist. Whenever no safe folder can be had, {@link #lock} throws and nothing is written.
 */
public final class PrivateRecordFolder {

    private final Path directory;
    private final PathProtection protection;
    private final UserPrincipal owner;
    private final WellKnownAccounts accounts;

    /**
     * A folder of records.
     *
     * @param directory the folder of the records
     * @param protection who may use the records; what it creates belongs to {@code owner}
     * @param owner the account of this process, on the file system of {@code directory}
     * @param accounts the names of the well-known accounts, asked only where the volume has ACLs
     */
    public PrivateRecordFolder(Path directory, PathProtection protection, UserPrincipal owner, WellKnownAccounts accounts) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath();
        this.protection = Objects.requireNonNull(protection, "protection");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
    }

    /**
     * Returns the folder of the records.
     *
     * @return the folder
     */
    public Path directory() {
        return directory;
    }

    /**
     * Makes the folders ready, checks them and takes the lock named {@code name}, which keeps every other holder of that name out until it is closed.
     *
     * @param name a single file name for the lock file, which stays in the folder
     * @param wait how long to wait for another holder
     * @return the held lock, through which the records are read and written
     * @throws FileLocks.Busy when {@code wait} passes first
     * @throws IOException when no safe folder can be had
     * @throws java.nio.file.InvalidPathException when {@code name} is no single file name
     */
    public Locked lock(String name, Duration wait) throws IOException {
        PinnedDirectory.requireChildName(name);
        Objects.requireNonNull(wait, "wait");
        prepare();
        Path lockFile = directory.resolve(name);
        if (PathGuards.attributesIfPresent(lockFile, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
            createLockFile(lockFile);
        }
        requirePrivateFile(lockFile);
        return new Locked(FileLocks.lock(lockFile, wait));
    }

    private void prepare() throws IOException {
        PathGuards.requirePlainStepsBack(directory);
        FileKind kind = FileKind.of(directory).orElseThrow(() -> new IOException("Private record protection is unavailable"));
        Path parent = directory.getParent();
        Path home = parent == null ? null : parent.getParent();
        if (parent == null || home == null) {
            throw new IOException("A folder of private records needs two folders above it: " + directory);
        }
        // with permission bits the trusted ancestor is a plain folder that the account owns
        requireTrusted(home);
        createPrivateFolder(parent);
        if (kind == FileKind.ACL) {
            requireTrusted(parent);
        } else {
            requirePrivateFolder(parent);
        }
        createPrivateFolder(directory);
        requirePrivateFolder(directory);
    }

    private void requireTrusted(Path folder) throws IOException {
        Predicate<UserPrincipal> administrative = principal -> {
            try {
                return accounts.isAdministrative(principal);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        };
        try {
            TrustedAncestor.require(folder, owner, administrative);
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    /** Creates the folder, private, when it is absent; another process may make it at the same time, and the caller's check then judges it. */
    private void createPrivateFolder(Path folder) throws IOException {
        if (PathGuards.attributesIfPresent(folder, LinkOption.NOFOLLOW_LINKS).isPresent()) {
            return;
        }
        try {
            Files.createDirectory(folder, protection.creation(folder, true));
        } catch (FileAlreadyExistsException race) {
            if (PathGuards.attributesIfPresent(folder, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                throw race;
            }
            return;
        }
        settle(folder);
    }

    private void createLockFile(Path file) throws IOException {
        try {
            Files.createFile(file, protection.creation(file, false));
        } catch (FileAlreadyExistsException race) {
            if (PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                throw race;
            }
            return;
        }
        settle(file);
    }

    /**
     * For a path this process has just created, before a byte of a record is written: takes it over for the account (a process that runs elevated owns what it creates as the
     * administrators) and leaves only the entries of the protection. A path that stays open is deleted again, so that no later run finds it.
     */
    private void settle(Path justMade) throws IOException {
        try (PendingCleanup cleanup = new PendingCleanup(PinnedDirectory.real(justMade))) {
            protection.settleNew(justMade);
            cleanup.keep();
        } catch (ExposedPathException exposed) {
            throw new IOException("A new private record path is not private: " + justMade, exposed);
        }
    }

    private void requirePrivateFolder(Path folder) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!OwnFiles.isOwnDirectory(attributes) || !Objects.equals(owner, Files.getOwner(folder, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("A folder of private records is not a private folder: " + folder);
        }
        requireNoExposure(folder, true);
    }

    private void requirePrivateFile(Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || PathGuards.isLinkOrReparse(attributes) || !Objects.equals(owner, Files.getOwner(file, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("A private record is not a private regular file: " + file);
        }
        requireNoExposure(file, false);
    }

    private void requireNoExposure(Path path, boolean folder) throws IOException {
        List<Exposure> found = protection.inspect(path, folder);
        if (!found.isEmpty()) {
            throw new IOException("A private record path has permissions outside the current account: " + path, new ExposedPathException(path, found));
        }
    }

    /** The records, while the lock is held. Each call checks the folder and the record it touches again. */
    public final class Locked implements AutoCloseable {

        private final FileLocks.Held held;
        private boolean closed;

        private Locked(FileLocks.Held held) {
            this.held = held;
        }

        /**
         * Returns the bytes of a record.
         *
         * @param name the record
         * @param maxBytes the most bytes a record has
         * @return the bytes, or empty when there is no such record
         * @throws IOException when the record is not private, is larger than {@code maxBytes} or cannot be read
         */
        public Optional<byte[]> read(String name, int maxBytes) throws IOException {
            Path file = recordFile(name);
            if (maxBytes < 0) {
                throw new IllegalArgumentException("maxBytes must not be negative");
            }
            if (PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                return Optional.empty();
            }
            requirePrivateFile(file);
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                long size = channel.size();
                if (size > maxBytes) {
                    throw new IOException("The size of a private record is invalid: " + file);
                }
                ByteBuffer buffer = ByteBuffer.allocate((int) size);
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer) < 0) {
                        throw new IOException("A private record ended unexpectedly: " + file);
                    }
                }
                return Optional.of(buffer.array());
            }
        }

        /**
         * Writes a record in one step, so that a reader sees the old bytes or the new ones.
         *
         * @param name the record
         * @param content its bytes
         * @throws IOException when the folder or the record is not private, or the record cannot be written
         */
        public void write(String name, byte[] content) throws IOException {
            Path file = recordFile(name);
            Objects.requireNonNull(content, "content");
            requirePrivateFolder(directory);
            if (PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).isPresent()) {
                requirePrivateFile(file);
            }
            NewFile secret = NewFile.of(PinnedDirectory.NewFileMode.PRIVATE).over(AtomicFiles.Existing.PLAIN_FILE).protectedBy(protection);
            // the folder itself is no link (checked above), a folder above it may be one
            try (PinnedDirectory folder = PinnedDirectory.open(directory.toRealPath())) {
                folder.writeAtomic(name, secret, out -> out.write(content));
            } catch (ExposedPathException exposed) {
                throw new IOException("A new private record is not private: " + file, exposed);
            }
            requirePrivateFile(file);
        }

        /**
         * Removes a record.
         *
         * @param name the record
         * @return whether there was one
         * @throws IOException when what stands there is not a private record or cannot be removed
         */
        public boolean delete(String name) throws IOException {
            Path file = recordFile(name);
            if (PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                return false;
            }
            requirePrivateFile(file);
            Files.delete(file);
            return true;
        }

        /**
         * Returns the names in the folder, lock files included.
         *
         * @return the names, sorted
         * @throws IOException when the folder is not private or cannot be listed
         */
        public List<String> names() throws IOException {
            requireOpen();
            requirePrivateFolder(directory);
            try (PinnedDirectory folder = PinnedDirectory.open(directory.toRealPath())) {
                return folder.listNames();
            }
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                held.close();
            }
        }

        private Path recordFile(String name) {
            requireOpen();
            return directory.resolve(PinnedDirectory.requireChildName(name));
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("The lock of the records is released");
            }
        }
    }
}
