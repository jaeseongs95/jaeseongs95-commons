// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.ClosedDirectoryStreamException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * {@link PinnedDirectory} backed by a {@link SecureDirectoryStream}, issuing every operation relative to the pinned
 * directory descriptor with {@link LinkOption#NOFOLLOW_LINKS}.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class SecureDirectoryStreamPinnedDirectory implements PinnedDirectory {

    private static final int READ_BUFFER_BYTES = 8192;

    @Getter
    private final Path path;
    private final Object fileKey;
    private final SecureDirectoryStream<Path> stream;
    private final AtomicBoolean closed = new AtomicBoolean();

    static SecureDirectoryStreamPinnedDirectory create(Path path, BasicFileAttributes expected,
            SecureDirectoryStream<Path> stream) throws IOException {
        try (Unowned unowned = new Unowned(stream)) {
            BasicFileAttributes opened = stream.getFileAttributeView(BasicFileAttributeView.class).readAttributes();
            if (PathGuards.isLinkOrReparse(opened)) {
                throw new FileSystemException(path.toString(), null, "symbolic link or reparse point");
            }
            if (!opened.isDirectory()) {
                throw new FileSystemException(path.toString(), null, "not a directory");
            }
            Object expectedKey = expected.fileKey();
            Object openedKey = opened.fileKey();
            if (expectedKey == null || openedKey == null || !Objects.equals(expectedKey, openedKey)) {
                throw new FileSystemException(path.toString(), null, "pinned directory identity mismatch");
            }
            return new SecureDirectoryStreamPinnedDirectory(path, openedKey, unowned.take());
        }
    }

    /** A stream that no pinned directory owns yet: closed when the checks of {@link #create} do not end in one. */
    @RequiredArgsConstructor
    private static final class Unowned implements AutoCloseable {

        private final SecureDirectoryStream<Path> stream;
        private boolean taken;

        SecureDirectoryStream<Path> take() {
            taken = true;
            return stream;
        }

        @Override
        public void close() throws IOException {
            if (!taken) {
                stream.close();
            }
        }
    }

    @Override
    public PinnedDirectory openDirectory(String name) throws IOException {
        PinnedDirectory.requireChildName(name);
        ensureOpen();
        verifyUnchanged();
        Path child = child(name);
        BasicFileAttributes attrs = readChildAttributes(child);
        if (PathGuards.isLinkOrReparse(attrs)) {
            throw new FileSystemException(path.resolve(name).toString(), null, "symbolic link or reparse point");
        }
        if (!attrs.isDirectory()) {
            throw new FileSystemException(path.resolve(name).toString(), null, "not a directory");
        }
        SecureDirectoryStream<Path> childStream = stream.newDirectoryStream(child, LinkOption.NOFOLLOW_LINKS);
        return create(path.resolve(name), attrs, childStream);
    }

    @Override
    public void copyTo(String name, long maxBytes, OutputStream out) throws IOException {
        PinnedDirectory.requireChildName(name);
        Objects.requireNonNull(out, "out");
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative");
        }
        ensureOpen();
        verifyUnchanged();
        Path child = child(name);
        BasicFileAttributes before = requirePlainRegularFile(child);
        try (SeekableByteChannel channel = openToCopy(child, before)) {
            String tooLarge = "larger than " + maxBytes + " bytes";
            if (requirePlainRegularFile(child).size() > maxBytes) {
                throw new FileSystemException(path.resolve(name).toString(), null, tooLarge);
            }
            copyBounded(channel, child, maxBytes, out, tooLarge);
        }
    }

    @Override
    public long copySizedTo(String name, OutputStream out) throws IOException {
        PinnedDirectory.requireChildName(name);
        Objects.requireNonNull(out, "out");
        ensureOpen();
        verifyUnchanged();
        Path child = child(name);
        BasicFileAttributes before = requirePlainRegularFile(child);
        try (SeekableByteChannel channel = openToCopy(child, before)) {
            long size = channel.size();
            if (copyBounded(channel, child, size, out, "the file grew while it was copied") < size) {
                throw new FileSystemException(path.resolve(name).toString(), null, "the file shrank while it was copied");
            }
            return size;
        }
    }

    /** Opens the file that {@code before} describes; another file that took its name since is refused. */
    private SeekableByteChannel openToCopy(Path child, BasicFileAttributes before) throws IOException {
        SeekableByteChannel channel = stream.newByteChannel(child, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
        boolean same = false;
        try {
            Object key = before.fileKey();
            same = key != null && Objects.equals(key, requirePlainRegularFile(child).fileKey());
        } finally {
            if (!same) {
                channel.close();
            }
        }
        if (!same) {
            throw new FileSystemException(path.resolve(child.toString()).toString(), null, "file changed while opening");
        }
        return channel;
    }

    /** Hands the open file over in pieces, at most {@code maxBytes}, and answers how many bytes that were; a byte more is refused as {@code tooMuch}. */
    private long copyBounded(SeekableByteChannel channel, Path child, long maxBytes, OutputStream out, String tooMuch) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(READ_BUFFER_BYTES);
        long total = 0;
        while (true) {
            int read = channel.read(buffer);
            if (read < 0) {
                return total;
            }
            if (read == 0) {
                continue;
            }
            buffer.flip();
            int chunk = buffer.remaining();
            if (chunk > maxBytes - total) {
                throw new FileSystemException(path.resolve(child.toString()).toString(), null, tooMuch);
            }
            out.write(buffer.array(), buffer.arrayOffset() + buffer.position(), chunk);
            total += chunk;
            buffer.clear();
        }
    }

    @Override
    public void writeAtomic(String name, NewFile file, Content content) throws IOException {
        PinnedDirectory.requireChildName(name);
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(content, "content");
        ensureOpen();
        verifyUnchanged();
        Path target = child(name);
        requireReplaceable(target, file.existing());
        Path temp = child(PinnedDirectory.newTemporaryName());
        PathProtection protection = file.protection();
        FileAttribute<?>[] creation = protection == null
                ? FileModes.creation(path, file.permissions()) : protection.creation(path.resolve(temp.toString()), false);
        // the file stays open until it has the name or is deleted: the key of an open file is given to no other file
        try (SeekableByteChannel channel = stream.newByteChannel(
                temp,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS),
                creation)) {
            Object written = requirePlainRegularFile(temp).fileKey();
            try (Unfinished unfinished = new Unfinished(temp, written)) {
                if (protection != null) {
                    protection.settleNew(path.resolve(temp.toString()));
                    requireSameFile(temp, written);
                }
                try (ContentOutput out = new ContentOutput(
                        (bytes, offset, length) -> writeAll(channel, bytes, offset, length))) {
                    content.writeTo(out);
                }
                requireSameFile(temp, written);
                giveAccess(temp, file);
                if (channel instanceof FileChannel fileChannel) {
                    fileChannel.force(true);
                }
                verifyUnchanged();
                requireReplaceable(target, file.existing());
                requireSameFile(temp, written);
                if (file.existing() == AtomicFiles.Existing.NOTHING) {
                    publishNew(temp, target);
                } else {
                    stream.move(temp, stream, target);
                }
                requireSameFile(target, written);
                unfinished.finish();
            }
        }
    }

    /**
     * Gives the new file a name that has to be free. The directory stream has no rename that does not replace, so it is done by the paths, as {@link AtomicFiles#createNew}
     * does it: a hard link, which the system refuses when the name is taken, and the turns of a lock file where there are no hard links. The folder is looked at before
     * and after.
     */
    private void publishNew(Path temp, Path target) throws IOException {
        Path folder = path.toAbsolutePath().normalize();
        if (!AtomicFiles.createNew(folder.resolve(temp.toString()), folder.resolve(target.toString()))) {
            throw new FileAlreadyExistsException(path.resolve(target.toString()).toString());
        }
        verifyUnchanged();
    }

    /** The name of an entry as a path of the file system of the folder, which the directory stream takes. */
    private Path child(String name) {
        return path.getFileSystem().getPath(name);
    }

    private static void writeAll(SeekableByteChannel channel, byte[] bytes, int offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes, offset, length);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    /** Requires the entry {@code child} to be the plain file with this key, not one that took its name since. */
    private void requireSameFile(Path child, @Nullable Object expected) throws IOException {
        if (expected == null || !Objects.equals(expected, requirePlainRegularFile(child).fileKey())) {
            throw new FileSystemException(path.resolve(child.toString()).toString(), null, "file changed while it was written");
        }
    }

    /**
     * Gives the new file its owner, its group and its exact mode, relative to the open directory. The mode comes last: it is
     * the one the new owner gets, and a change of the owner may take a part of it.
     */
    private void giveAccess(Path child, NewFile file) throws IOException {
        UserPrincipal owner = file.owner();
        GroupPrincipal group = file.group();
        if (!file.exact() && owner == null && group == null) {
            return;
        }
        PosixFileAttributeView posix = findPosixView(child);
        if (posix == null) {
            if (owner != null || group != null) {
                throw new FileSystemException(path.resolve(child.toString()).toString(), null,
                        "the file system has no POSIX owner and group");
            }
            return;
        }
        if (owner != null || group != null) {
            // only what differs is changed: an account that is not root may keep its own file and group
            PosixFileAttributes now = posix.readAttributes();
            if (owner != null && !Objects.equals(owner, now.owner())) {
                posix.setOwner(owner);
            }
            if (group != null && !Objects.equals(group, now.group())) {
                posix.setGroup(group);
            }
        }
        posix.setPermissions(PosixFilePermissions.fromString(file.permissions()));
    }

    @NullUnmarked
    private @Nullable PosixFileAttributeView findPosixView(Path child) {
        return stream.getFileAttributeView(child, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void moveWithin(String sourceName, String targetName, AtomicFiles.Existing existing) throws IOException {
        PinnedDirectory.requireChildName(sourceName);
        PinnedDirectory.requireChildName(targetName);
        Objects.requireNonNull(existing, "existing");
        ensureOpen();
        verifyUnchanged();
        Path source = child(sourceName);
        Path target = child(targetName);
        Object moved = requirePlainRegularFile(source).fileKey();
        if (Objects.equals(sourceName, targetName)) {
            return;
        }
        // without its key the moved file could not be told from another one afterwards, so it stays where it is
        if (moved == null) {
            throw new FileSystemException(path.resolve(sourceName).toString(), null, "the file system gives files no key");
        }
        requireReplaceable(target, existing);
        stream.move(source, stream, target);
        requireSameFile(target, moved);
    }

    @Override
    public void deleteIfExists(String name) throws IOException {
        PinnedDirectory.requireChildName(name);
        ensureOpen();
        verifyUnchanged();
        Path child = child(name);
        BasicFileAttributes attrs = readChildAttributesIfPresent(child);
        if (attrs == null) {
            return;
        }
        if (PathGuards.isLinkOrReparse(attrs)) {
            throw new FileSystemException(path.resolve(name).toString(), null, "symbolic link or reparse point");
        }
        deletePlainIfPresent(child, attrs.isDirectory());
    }

    private void deletePlainIfPresent(Path child, boolean directory) throws IOException {
        try {
            if (directory) {
                stream.deleteDirectory(child);
            } else {
                stream.deleteFile(child);
            }
        } catch (NoSuchFileException absent) {
            // Entry vanished between inspection and deletion; re-verify the pinned directory handle still matches.
            verifyUnchanged();
        }
    }

    @Override
    public boolean isRegularFile(String name) throws IOException {
        PinnedDirectory.requireChildName(name);
        ensureOpen();
        verifyUnchanged();
        BasicFileAttributes attrs = readChildAttributesIfPresent(child(name));
        return attrs != null && !PathGuards.isLinkOrReparse(attrs) && attrs.isRegularFile();
    }

    @Override
    public boolean isDirectory(String name) throws IOException {
        PinnedDirectory.requireChildName(name);
        ensureOpen();
        verifyUnchanged();
        BasicFileAttributes attrs = readChildAttributesIfPresent(child(name));
        return attrs != null && !PathGuards.isLinkOrReparse(attrs) && attrs.isDirectory();
    }

    @Override
    public List<String> listNames() throws IOException {
        ensureOpen();
        verifyUnchanged();
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> listing = stream.newDirectoryStream(child("."), LinkOption.NOFOLLOW_LINKS)) {
            if (listing instanceof SecureDirectoryStream<Path> listedSecure) {
                BasicFileAttributes listedAttrs =
                        listedSecure.getFileAttributeView(BasicFileAttributeView.class).readAttributes();
                if (PathGuards.isLinkOrReparse(listedAttrs) || !Objects.equals(fileKey, listedAttrs.fileKey())) {
                    throw new FileSystemException(path.toString(), null, "pinned directory changed during listing");
                }
            }
            for (Path entry : listing) {
                Path fileName = entry.getFileName();
                if (fileName == null) {
                    continue;
                }
                String name = fileName.toString();
                if (!".".equals(name) && !"..".equals(name)) {
                    names.add(name);
                }
            }
        }
        Collections.sort(names);
        return List.copyOf(names);
    }

    @Override
    public void verifyUnchanged() throws IOException {
        ensureOpen();
        PathGuards.requirePlainDirectories(path, true);
        BasicFileAttributes currentPath = PathGuards.requirePlainDirectory(path);
        BasicFileAttributes held = stream.getFileAttributeView(BasicFileAttributeView.class).readAttributes();
        if (PathGuards.isLinkOrReparse(held) || !held.isDirectory()) {
            throw new FileSystemException(path.toString(), null, "pinned directory is no longer a plain directory");
        }
        if (!Objects.equals(fileKey, held.fileKey()) || !Objects.equals(fileKey, currentPath.fileKey())) {
            throw new FileSystemException(path.toString(), null, "pinned directory changed on disk");
        }
    }

    @Override
    public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            stream.close();
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new ClosedDirectoryStreamException();
        }
    }

    private BasicFileAttributes readChildAttributes(Path child) throws IOException {
        return stream.getFileAttributeView(child, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                .readAttributes();
    }

    private @Nullable BasicFileAttributes readChildAttributesIfPresent(Path child) throws IOException {
        try {
            return readChildAttributes(child);
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    private BasicFileAttributes requirePlainRegularFile(Path child) throws IOException {
        BasicFileAttributes attrs = readChildAttributes(child);
        if (PathGuards.isLinkOrReparse(attrs)) {
            throw new FileSystemException(path.resolve(child).toString(), null, "symbolic link or reparse point");
        }
        if (!attrs.isRegularFile()) {
            throw new FileSystemException(path.resolve(child).toString(), null, "not a regular file");
        }
        return attrs;
    }

    /** Requires what has the name {@code target}, if anything does, to be something that {@code allowed} lets a file replace. */
    private void requireReplaceable(Path target, AtomicFiles.Existing allowed) throws IOException {
        BasicFileAttributes existing = readChildAttributesIfPresent(target);
        if (existing == null) {
            return;
        }
        String entry = path.resolve(target).toString();
        if (allowed == AtomicFiles.Existing.NOTHING) {
            throw new FileAlreadyExistsException(entry);
        }
        if (existing.isDirectory()) {
            throw new FileSystemException(entry, null, "target is a directory");
        }
        if (allowed == AtomicFiles.Existing.PLAIN_FILE && PathGuards.isLinkOrReparse(existing)) {
            throw new FileSystemException(entry, null, "symbolic link or reparse point");
        }
    }

    /**
     * The temporary file of a write, deleted unless the write finished; a failure to delete it is kept as a suppressed exception
     * of what stopped the write. Only the file that was created is deleted: when its name leads to another file since, or when
     * the file system told no key for it, what has the name is left. The JDK deletes an entry by its name only, not by an open
     * file, so a file that takes the name between the look at its key and the deletion is deleted all the same.
     */
    @RequiredArgsConstructor
    private final class Unfinished implements AutoCloseable {

        private final Path temp;
        private final @Nullable Object written;
        private boolean finished;

        void finish() {
            finished = true;
        }

        @Override
        public void close() throws IOException {
            if (finished || written == null) {
                return;
            }
            BasicFileAttributes attrs = readChildAttributesIfPresent(temp);
            if (attrs != null && Objects.equals(written, attrs.fileKey())) {
                stream.deleteFile(temp);
            }
        }
    }
}
