// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

import javax.crypto.SecretKey;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;
import io.github.jaeseongs95.commons.crypto.SegmentException;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.OwnFiles;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.securefiles.UnsafePathException;

/**
 * Encrypted files that grow by appending: a file is {@code <root>/<folder>/<name>} ({@link Blob}) and a run of segments ({@link SegmentCipher}). A chunk is one segment; the finish
 * appends the empty segment marked "last". Everything here is file input and output; what the recorded length, the sequence numbers and the keys are is the caller's to keep.
 *
 * <p><b>Appending.</b> The one byte past the end of the file is locked with {@code tryLock} and never waited for; inside the lock the length of the file is compared with the recorded
 * bytes. Equal: the segment is appended and forced. Shorter: the file is damaged. Longer: the tail is a whole segment that was appended and not recorded (it is never cut off: it is
 * kept when it holds the same bytes, and the chunk is a conflict when it holds others), or what a write that was stopped halfway left (fewer bytes than the segment that they begin, or
 * nothing but zeros; it is cut off and the segment is written in its place), or damage, which is a conflict and stays as it is.
 *
 * <p><b>What the lock keeps apart.</b> It keeps the appenders of one file apart inside the one process that appends. Inside one JVM the lock table of the JDK refuses a second lock on
 * the same file; between two processes the lock is that of the operating system, and on a POSIX system it is released when the process closes any other channel of the file. A second
 * process must never append to a file without a guard of its own.
 *
 * <p>Every failure is a {@link SegmentStoreException}; only a failure of the caller's stream in {@link #stream} is passed on as it is.
 */
public final class SegmentStore {

    /**
     * How a store is laid out and bounded.
     *
     * @param quarantineFolder the folder below the root that files go to instead of being deleted
     * @param maxPlainBytes the most plain bytes of one segment, which is also the most of one page
     * @param diskMarginBytes the bytes that stay free on the disk after a write
     * @param mayCreateRoot whether the root folder is made, private, when it is missing; otherwise it has to exist
     */
    public record Options(String quarantineFolder, int maxPlainBytes, long diskMarginBytes, boolean mayCreateRoot) {
        /** Checks the values. */
        public Options {
            PinnedDirectory.requireChildName(quarantineFolder);
            if (maxPlainBytes < 1 || maxPlainBytes > Integer.MAX_VALUE - SegmentCipher.OVERHEAD) {
                throw new IllegalArgumentException("maxPlainBytes is out of range: " + maxPlainBytes);
            }
            if (diskMarginBytes < 0) {
                throw new IllegalArgumentException("diskMarginBytes must not be negative");
            }
        }
    }

    /**
     * One file of the store.
     *
     * @param folder the folder below the root
     * @param name the file in it
     * @param aadPrefix the bytes that name the file in the additional data of its segments ({@link SegmentCipher#aadPrefix})
     */
    public record Blob(String folder, String name, byte[] aadPrefix) {
        /** Checks the names and copies the prefix. */
        public Blob {
            PinnedDirectory.requireChildName(folder);
            PinnedDirectory.requireChildName(name);
            aadPrefix = aadPrefix.clone();
        }

        @Override
        public byte[] aadPrefix() {
            return aadPrefix.clone();
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Blob(String otherFolder, String otherName, byte[] otherPrefix)
                    && folder.equals(otherFolder) && name.equals(otherName) && Arrays.equals(aadPrefix, otherPrefix);
        }

        @Override
        public int hashCode() {
            return Objects.hash(folder, name, Arrays.hashCode(aadPrefix));
        }

        @Override
        public String toString() {
            return "Blob[" + folder + "/" + name + "]";
        }
    }

    /**
     * One page of the plain content of a file.
     *
     * @param data the bytes; the text of a page says how many there are and never what they are
     * @param offset where they start
     * @param totalSize the size of the whole content
     */
    public record Page(byte[] data, long offset, long totalSize) {

        @Override
        public boolean equals(@Nullable Object other) {
            return this == other || other instanceof Page(byte[] otherData, long otherOffset, long otherTotalSize)
                    && offset == otherOffset && totalSize == otherTotalSize && Arrays.equals(data, otherData);
        }

        @Override
        public int hashCode() {
            return Objects.hash(Arrays.hashCode(data), offset, totalSize);
        }

        @Override
        public String toString() {
            return "Page[data=" + data.length + " bytes, offset=" + offset + ", totalSize=" + totalSize + "]";
        }
    }

    /**
     * What the whole file holds when every segment has been opened.
     *
     * @param sizeBytes the number of plain bytes
     * @param sha256 their SHA-256 in lower-case hex
     */
    public record Content(long sizeBytes, String sha256) {
    }

    /**
     * A file of the store.
     *
     * @param folder the folder it is in
     * @param name its name
     * @param lastModified when it was last written
     */
    public record StoredFile(String folder, String name, Instant lastModified) {
    }

    /** The one byte that appenders lock: past the end of any file. A lock of the data would make the reads wait where locks are mandatory. */
    private static final long LOCK_POSITION = Long.MAX_VALUE - 1;

    private final Path root;
    private final OwnFiles files;
    private final SegmentCipher cipher;
    private final Options options;

    /**
     * A store.
     *
     * @param root the folder of the files
     * @param files how the files and folders are made and opened
     * @param cipher how a segment is sealed
     * @param options the layout and the bounds
     */
    public SegmentStore(Path root, OwnFiles files, SegmentCipher cipher, Options options) {
        this.root = Objects.requireNonNull(root, "root");
        this.files = Objects.requireNonNull(files, "files");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.options = Objects.requireNonNull(options, "options");
    }

    /** Makes the root (where the options allow it) and the quarantine folder when they are missing and requires both to be folders. */
    public void prepare() {
        guarded(() -> {
            prepareRoot();
            files.ensureDirectory(quarantineDirectory());
            return null;
        });
    }

    /**
     * Refuses a write when the usable space of the disk of the root, less the bytes to write, is below the margin. The root is made first where the options allow it. A disk that
     * cannot be read is no full disk but a failure of the storage.
     *
     * @param requestedBytes the bytes to be written
     * @throws SegmentStoreException with {@link SegmentStoreException.Reason#FULL}, {@code IO} or {@code UNSAFE}
     */
    public void requireSpace(long requestedBytes) {
        guarded(() -> {
            prepareRoot();
            long usable = Files.getFileStore(root).getUsableSpace();
            if (!hasRoom(usable, requestedBytes, options.diskMarginBytes())) {
                throw SegmentStoreException.of(SegmentStoreException.Reason.FULL, requestedBytes, usable, options.diskMarginBytes());
            }
            return null;
        });
    }

    /** Whether {@code margin}, which is never negative, stays free of {@code usable} after the write; no size makes it overflow. */
    static boolean hasRoom(long usable, long requestedBytes, long margin) {
        return usable >= margin && requestedBytes <= usable - margin;
    }

    /**
     * An upper bound of the bytes that {@code fileCount} files of {@code totalBytes} plain bytes take on disk: every segment costs {@link SegmentCipher#OVERHEAD}, a file has at
     * most {@code max(minChunks, ceil(size / minChunk))} chunks of at least one byte, and one end mark.
     *
     * @param totalBytes the plain bytes of all files; a negative number counts as none
     * @param fileCount the number of files; fewer than one counts as one
     * @param minChunk the size that the chunks of a large file have at least on average
     * @param minChunks the chunks that a file may have whatever its size
     * @return the bound, {@link Long#MAX_VALUE} where it does not fit
     */
    public static long upperBound(long totalBytes, long fileCount, int minChunk, int minChunks) {
        if (minChunk < 1 || minChunks < 1) {
            throw new IllegalArgumentException("minChunk and minChunks must be at least 1");
        }
        long bytes = Math.max(0L, totalBytes);
        long count = Math.max(1L, fileCount);
        long chunks = Math.min(bytes, saturatedAdd(saturatedMultiply(count, minChunks), bytes / minChunk));
        return saturatedAdd(bytes, saturatedMultiply(saturatedAdd(chunks, count), SegmentCipher.OVERHEAD));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform has SHA-256", impossible);
        }
    }

    private static long saturatedAdd(long a, long b) {
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }

    private static long saturatedMultiply(long a, long b) {
        return b != 0 && a > Long.MAX_VALUE / b ? Long.MAX_VALUE : a * b;
    }

    /**
     * Appends the chunk as segment number {@code sequence}, in the place of what a write that was stopped halfway left.
     *
     * @param blob the file
     * @param key its key
     * @param storedBytes the length of the file as recorded
     * @param sequence the number of the chunk; the file of chunk 0 is made
     * @param plain the chunk, of 1 to {@code maxPlainBytes} bytes
     * @param chunkSha256 the SHA-256 of the chunk, with which a tail that is there already is compared
     * @return the length of the file after the chunk: what is to be recorded
     * @throws SegmentStoreException {@code BUSY} when the lock is held, {@code CHUNK_CONFLICT} when the tail holds another chunk or is damaged, {@code CORRUPTED} when the file is
     *     shorter than recorded or a file that has chunks is gone, {@code FULL}, {@code UNSAFE} or {@code IO}
     */
    public long append(Blob blob, SecretKey key, long storedBytes, long sequence, byte[] plain, byte[] chunkSha256) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(chunkSha256, "chunkSha256");
        if (plain.length < 1 || plain.length > options.maxPlainBytes()) {
            throw new IllegalArgumentException("a chunk has 1 to " + options.maxPlainBytes() + " bytes: " + plain.length);
        }
        Path file = pathOf(blob);
        return guarded(() -> {
            prepareFolder(blob.folder());
            // A finished file is closed by its data (the valid end segment right after the recorded bytes), never by its permission bit: the finish made it read only, so opening
            // it for writing would fail as a failure of the disk where the answer is a conflict.
            if (isPresent(file) && endSegmentFollows(file, blob, key, storedBytes, sequence)) {
                throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT);
            }
            try (FileChannel channel = openForAppend(file, storedBytes, sequence);
                    FileLock lock = channel.tryLock(LOCK_POSITION, 1, false)) {
                if (lock == null) {
                    throw SegmentStoreException.of(SegmentStoreException.Reason.BUSY);
                }
                long size = channel.size();
                if (size > storedBytes && isTorn(channel, storedBytes, size, maxSegment())) {
                    channel.truncate(storedBytes);
                    size = storedBytes;
                }
                if (size == storedBytes) {
                    requireSpace(plain.length + (long) SegmentCipher.OVERHEAD);
                    byte[] segment = cipher.seal(key, blob.aadPrefix(), sequence, false, plain);
                    SegmentFiles.write(channel, size, segment);
                    channel.force(true);
                    return size + segment.length;
                }
                if (size > storedBytes) {
                    requireSameTail(channel, storedBytes, size, blob, key, sequence, chunkSha256);
                    return size;
                }
                throw SegmentStoreException.corrupted(null);
            }
        });
    }

    /**
     * The plain bytes of a recorded chunk of an unfinished file.
     *
     * @param blob the file
     * @param key its key
     * @param position where the segment of the chunk begins
     * @param storedBytes the length of the file as recorded
     * @param sequence the number of the chunk
     * @return the chunk
     * @throws SegmentStoreException {@code CORRUPTED} when the file is missing or the segment does not hold, {@code UNSAFE} or {@code IO}
     */
    public byte[] recorded(Blob blob, SecretKey key, long position, long storedBytes, long sequence) {
        Path file = pathOf(blob);
        return guarded(() -> {
            requireStored(file);
            try (FileChannel channel = files.openRead(file)) {
                return openSegment(key, blob.aadPrefix(), sequence, false, readBody(channel, position, storedBytes));
            }
        });
    }

    /**
     * Closes the file: inside the lock, with the file as long as recorded, every segment is opened and the size and SHA-256 of the plain bytes are checked against the declared ones;
     * only then the end mark is appended, in the place of what an earlier finish left of it halfway, and the file is made read only. A finish that fails before that leaves the bytes
     * as they were. A finish that is repeated after it succeeded finds the valid end mark, checks again and changes nothing.
     *
     * @param blob the file
     * @param key its key
     * @param storedBytes the length of the file as recorded
     * @param nextSequence the number of chunks
     * @param declaredSize the plain bytes the file is to hold
     * @param declaredSha256 their SHA-256
     * @return the length of the finished file
     * @throws SegmentStoreException {@code CHUNK_MISSING}, {@code SHORT}, {@code SIZE_MISMATCH}, {@code HASH_MISMATCH}, {@code BUSY}, {@code CORRUPTED}, {@code UNSAFE} or {@code IO}
     */
    public long finish(Blob blob, SecretKey key, long storedBytes, long nextSequence, long declaredSize, byte[] declaredSha256) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(declaredSha256, "declaredSha256");
        Path file = pathOf(blob);
        return guarded(() -> {
            prepareFolder(blob.folder());
            // Whether the file is closed is decided from its data, never from its permission bit: a process that runs as root can write a read-only file.
            boolean exists = isPresent(file);
            boolean sealed = exists && endSegmentFollows(file, blob, key, storedBytes, nextSequence);
            if (exists && !sealed) {
                FileModes.makeWritable(file);
            }
            try (FileChannel channel = sealed ? files.openRead(file) : openForFinish(file, blob, key, storedBytes, nextSequence);
                    FileLock lock = channel.tryLock(LOCK_POSITION, 1, sealed)) {
                if (lock == null) {
                    throw SegmentStoreException.of(SegmentStoreException.Reason.BUSY);
                }
                long size = channel.size();
                if (size < storedBytes) {
                    throw SegmentStoreException.corrupted(null);
                }
                // the first look was taken without the lock: another finish may have closed the file since, so decide again inside it
                boolean marked = size - storedBytes == SegmentCipher.OVERHEAD && isEndMark(channel, storedBytes, blob, key, nextSequence);
                if (sealed && !marked) {
                    // nothing of this class opens a closed file again
                    throw SegmentStoreException.corrupted(null);
                }
                if (!marked && size > storedBytes && !isTorn(channel, storedBytes, size, SegmentCipher.OVERHEAD)) {
                    throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_MISSING);
                }
                requireDeclared(walk(channel, storedBytes, nextSequence, blob, key), declaredSize, declaredSha256);
                if (marked) {
                    FileModes.makeReadOnly(file);
                    return size;
                }
                byte[] endMark = cipher.seal(key, blob.aadPrefix(), nextSequence, true, new byte[0]);
                channel.truncate(storedBytes);
                SegmentFiles.write(channel, storedBytes, endMark);
                channel.force(true);
                FileModes.makeReadOnly(file);
                return storedBytes + endMark.length;
            }
        });
    }

    /**
     * Writes the whole plain content into {@code out} in one pass. Every tag and the end mark are checked before this returns; what {@code out} got before a failure is a part.
     *
     * @param blob the file
     * @param key its key
     * @param out where the plain bytes go; it is not closed
     * @return the number of bytes written
     * @throws IOException when {@code out} cannot be written, which is passed on as it is
     * @throws SegmentStoreException {@code CORRUPTED} when the file is missing, cut short or a segment does not open, {@code UNSAFE} or {@code IO}
     */
    public long stream(Blob blob, SecretKey key, OutputStream out) throws IOException {
        Objects.requireNonNull(out, "out");
        Path file = pathOf(blob);
        byte[] prefix = blob.aadPrefix();
        try (FileChannel channel = guarded(() -> {
            requireStored(file);
            return files.openRead(file);
        })) {
            long size = guarded(channel::size);
            if (size == 0) {
                throw SegmentStoreException.corrupted(null);
            }
            long plainBytes = 0;
            long position = 0;
            long index = 0;
            while (position < size) {
                long at = position;
                byte[] body = guarded(() -> readBody(channel, at, size));
                long next = position + SegmentCipher.LENGTH_BYTES + body.length;
                boolean last = next == size;
                byte[] plain = openSegment(key, prefix, index, last, body);
                if (last) {
                    requireEmpty(plain);
                } else {
                    out.write(plain);
                    plainBytes += plain.length;
                }
                position = next;
                index++;
            }
            return plainBytes;
        }
    }

    /**
     * A page of the plain content: the segments that cover {@code [offset, offset + maxBytes)} are opened and their tags checked; the lengths are followed to the end of the file,
     * where the end mark has to be the last segment, so a cut-off tail, an end mark that was removed and a swapped segment are found. The bodies of the other segments are not read.
     *
     * @param blob the file
     * @param key its key
     * @param offset where the page starts, not negative
     * @param maxBytes the most bytes of the page, 1 to {@code maxPlainBytes}
     * @return the page
     * @throws SegmentStoreException {@code CORRUPTED} when the file is missing or its structure or a tag does not hold, {@code UNSAFE} or {@code IO}
     */
    public Page read(Blob blob, SecretKey key, long offset, int maxBytes) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (maxBytes < 1 || maxBytes > options.maxPlainBytes()) {
            throw new IllegalArgumentException("maxBytes is out of range: " + maxBytes);
        }
        Path file = pathOf(blob);
        byte[] prefix = blob.aadPrefix();
        return guarded(() -> {
            requireStored(file);
            try (FileChannel channel = files.openRead(file)) {
                long size = channel.size();
                long position = 0;
                long plainStart = 0;
                long index = 0;
                long wantedEnd = offset > Long.MAX_VALUE - maxBytes ? Long.MAX_VALUE : offset + maxBytes;
                ByteBuffer collected = ByteBuffer.allocate(maxBytes);
                while (position < size) {
                    // only the length is read to follow the structure; the body of a segment is read when it is opened
                    int length = SegmentFiles.readLength(channel, position, size, options.maxPlainBytes());
                    long next = position + SegmentCipher.LENGTH_BYTES + length;
                    boolean last = next == size;
                    long plainLength = SegmentCipher.plainLength(length);
                    boolean overlaps = !last && plainStart + plainLength > offset && plainStart < wantedEnd;
                    if (last || overlaps) {
                        byte[] plain = openSegment(key, prefix, index, last, SegmentFiles.readFully(channel, position + SegmentCipher.LENGTH_BYTES, length));
                        if (last) {
                            requireEmpty(plain);
                        } else {
                            int from = (int) Math.max(0, offset - plainStart);
                            int to = (int) Math.min(plain.length, wantedEnd - plainStart);
                            collected.put(plain, from, to - from);
                        }
                    }
                    plainStart += plainLength;
                    position = next;
                    index++;
                }
                if (size == 0) {
                    throw SegmentStoreException.corrupted(null);
                }
                return new Page(Arrays.copyOf(collected.array(), collected.position()), offset, plainStart);
            }
        });
    }

    /**
     * Opens every segment of a finished file.
     *
     * @param blob the file
     * @param key its key
     * @return the size and SHA-256 of the plain bytes
     * @throws SegmentStoreException {@code CORRUPTED} on any damage, {@code UNSAFE} or {@code IO}
     */
    public Content verify(Blob blob, SecretKey key) {
        Path file = pathOf(blob);
        byte[] prefix = blob.aadPrefix();
        return guarded(() -> {
            requireStored(file);
            try (FileChannel channel = files.openRead(file)) {
                long size = channel.size();
                if (size == 0) {
                    throw SegmentStoreException.corrupted(null);
                }
                MessageDigest digest = sha256();
                long position = 0;
                long index = 0;
                long plainBytes = 0;
                while (position < size) {
                    byte[] body = readBody(channel, position, size);
                    long next = position + SegmentCipher.LENGTH_BYTES + body.length;
                    boolean last = next == size;
                    byte[] plain = openSegment(key, prefix, index, last, body);
                    if (last) {
                        requireEmpty(plain);
                    } else {
                        digest.update(plain);
                        plainBytes += plain.length;
                    }
                    position = next;
                    index++;
                }
                return new Content(plainBytes, HexFormat.of().formatHex(digest.digest()));
            }
        });
    }

    /**
     * Writes a finished file again under another key and another name: every segment is opened and sealed for the new file, which is forced and made read only. The old file is not
     * touched. A new file that cannot be written in full is removed when it can be; a name that is taken is never overwritten.
     *
     * @param from the file
     * @param fromKey its key
     * @param to the new file
     * @param toKey the new key
     * @throws SegmentStoreException {@code CORRUPTED} when the old file does not pass, {@code UNSAFE} or {@code IO}
     */
    public void rekey(Blob from, SecretKey fromKey, Blob to, SecretKey toKey) {
        Objects.requireNonNull(fromKey, "fromKey");
        Objects.requireNonNull(toKey, "toKey");
        Path source = pathOf(from);
        Path target = pathOf(to);
        guarded(() -> {
            requireStored(source);
            prepareFolder(to.folder());
            files.createFile(target);
            return null;
        });
        try {
            guarded(() -> {
                reseal(source, from, fromKey, target, to, toKey);
                return null;
            });
        } catch (RuntimeException failure) {
            try {
                remove(to);
            } catch (SegmentStoreException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private void reseal(Path source, Blob from, SecretKey fromKey, Path target, Blob to, SecretKey toKey) throws IOException {
        try (FileChannel in = files.openRead(source); FileChannel out = files.openReadWrite(target)) {
            long size = in.size();
            long position = 0;
            long written = 0;
            long index = 0;
            while (position < size) {
                byte[] body = readBody(in, position, size);
                long next = position + SegmentCipher.LENGTH_BYTES + body.length;
                boolean last = next == size;
                byte[] plain = openSegment(fromKey, from.aadPrefix(), index, last, body);
                if (last) {
                    requireEmpty(plain);
                }
                byte[] sealed = cipher.seal(toKey, to.aadPrefix(), index, last, plain);
                SegmentFiles.write(out, written, sealed);
                written += sealed.length;
                position = next;
                index++;
            }
            if (size == 0) {
                throw SegmentStoreException.corrupted(null);
            }
            out.force(true);
            FileModes.makeReadOnly(target);
        }
    }

    /**
     * Whether the file is in its place (not in the quarantine).
     *
     * @param blob the file
     * @return whether a regular file is there
     * @throws SegmentStoreException {@code UNSAFE} when its folder is a link or a junction, behind which no file is of the store
     */
    public boolean exists(Blob blob) {
        return guarded(() -> {
            Path file = pathOf(blob);
            try {
                OwnFiles.requireOwnFolder(file);
            } catch (NoSuchFileException noFolder) {
                return false;
            }
            return PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).filter(BasicFileAttributes::isRegularFile).isPresent();
        });
    }

    /**
     * Every file of the folders of the root, the quarantine left out. A folder that is a link or a junction is not looked into.
     *
     * @return the files
     * @throws SegmentStoreException {@code IO} when the root or a folder cannot be listed
     */
    public List<StoredFile> list() {
        return guarded(() -> {
            List<StoredFile> found = new ArrayList<>();
            try (Stream<Path> folders = Files.list(root)) {
                for (Path folder : folders.toList()) {
                    if (!options.quarantineFolder().equals(nameOf(folder)) && PathGuards.attributesIfPresent(folder, LinkOption.NOFOLLOW_LINKS)
                            .filter(OwnFiles::isOwnDirectory).isPresent()) {
                        found.addAll(filesOf(folder));
                    }
                }
            }
            return found;
        });
    }

    /**
     * Every file of the quarantine. A quarantine that is not made yet is empty; a missing root is a failure.
     *
     * @return the files
     * @throws SegmentStoreException {@code IO} or {@code UNSAFE}
     */
    public List<StoredFile> listQuarantined() {
        return guarded(() -> {
            if (!isPresent(root)) {
                throw new NoSuchFileException(root.toString());
            }
            Path quarantine = quarantineDirectory();
            if (!isPresent(quarantine)) {
                return List.of();
            }
            OwnFiles.requireOwnDirectory(quarantine);
            return filesOf(quarantine);
        });
    }

    /**
     * Moves a file to the quarantine; nothing where there is none. A name that the quarantine has already is not overwritten.
     *
     * @param blob the file
     */
    public void quarantine(Blob blob) {
        guarded(() -> {
            Path file = pathOf(blob);
            if (isPresent(file)) {
                files.ensureDirectory(quarantineDirectory());
                move(file, quarantined(blob.name()));
            }
            return null;
        });
    }

    /**
     * Moves a quarantined file back to its place; nothing where the quarantine has none. A file in its place is not overwritten.
     *
     * @param blob the file
     */
    public void restore(Blob blob) {
        guarded(() -> {
            prepareFolder(blob.folder());
            Path held = quarantined(blob.name());
            if (isPresent(held)) {
                move(held, pathOf(blob));
            }
            return null;
        });
    }

    /**
     * Deletes the quarantined files that {@code deletable} accepts; the others stay.
     *
     * @param deletable asked with the name of each quarantined file
     * @return how many files were deleted
     */
    public int purge(Predicate<String> deletable) {
        Objects.requireNonNull(deletable, "deletable");
        int deleted = 0;
        for (StoredFile stored : listQuarantined()) {
            if (!deletable.test(stored.name())) {
                continue;
            }
            Path file = quarantined(stored.name());
            deleted += guarded(() -> {
                OwnFiles.requireOwnFolder(file);
                FileModes.makeWritable(file);
                return Files.deleteIfExists(file) ? 1 : 0;
            });
        }
        return deleted;
    }

    /**
     * Deletes a file.
     *
     * @param blob the file
     * @return whether there was one
     */
    public boolean remove(Blob blob) {
        Path file = pathOf(blob);
        return guarded(() -> {
            if (!isPresent(root.resolve(blob.folder()))) {
                return false;
            }
            OwnFiles.requireOwnFolder(file);
            if (!isPresent(file)) {
                return false;
            }
            FileModes.makeWritable(file);
            return Files.deleteIfExists(file);
        });
    }

    // ------------------------------------------------------------------------------------------------ details

    /** File work whose failures are those of the store. */
    @FunctionalInterface
    private interface Work<T extends @Nullable Object> {
        T run() throws IOException;
    }

    private static <T extends @Nullable Object> T guarded(Work<T> work) {
        try {
            return work.run();
        } catch (OverlappingFileLockException held) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.BUSY, held);
        } catch (UnsafePathException unsafe) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.UNSAFE, unsafe);
        } catch (IOException failure) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.IO, failure);
        }
    }

    private void prepareRoot() throws IOException {
        if (options.mayCreateRoot()) {
            files.ensureDirectory(root);
        } else {
            files.requireDirectory(root);
        }
    }

    private void prepareFolder(String folder) throws IOException {
        prepareRoot();
        files.ensureDirectory(root.resolve(folder));
    }

    private Path pathOf(Blob blob) {
        if (options.quarantineFolder().equals(blob.folder())) {
            throw new IllegalArgumentException("the quarantine is no folder of a file: " + blob);
        }
        return root.resolve(blob.folder()).resolve(blob.name());
    }

    private Path quarantineDirectory() {
        return root.resolve(options.quarantineFolder());
    }

    private Path quarantined(String name) {
        return quarantineDirectory().resolve(name);
    }

    private int maxSegment() {
        return options.maxPlainBytes() + SegmentCipher.OVERHEAD;
    }

    private static boolean isPresent(Path path) throws IOException {
        return PathGuards.attributesIfPresent(path, LinkOption.NOFOLLOW_LINKS).isPresent();
    }

    private static String nameOf(Path path) {
        return Objects.requireNonNull(path.getFileName(), "name").toString();
    }

    /** Requires the file of a recorded upload to be there: a missing one is damage, one that cannot be looked at is not. */
    private static void requireStored(Path file) throws IOException {
        if (!isPresent(file)) {
            throw SegmentStoreException.corrupted("file-missing");
        }
    }

    /**
     * Opens the file for an append. A request for the same chunk may have finished the file after the check of the end segment: it is read only then and holds more than this request
     * planned with, which is a conflict and no failure of the disk. The open refuses before any lock can be taken, so the file is looked at after the refusal.
     */
    private FileChannel openForAppend(Path file, long storedBytes, long sequence) throws IOException {
        try {
            return openForWriting(file, sequence == 0);
        } catch (AccessDeniedException refused) {
            if (PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).filter(attributes -> attributes.size() > storedBytes).isPresent()) {
                throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT, refused);
            }
            throw refused;
        }
    }

    /** Another finish may close the file between the check of the end segment and this open, which the read-only mark then refuses: the caller is told to come again. */
    private FileChannel openForFinish(Path file, Blob blob, SecretKey key, long storedBytes, long sequence) throws IOException {
        try {
            return openForWriting(file, sequence == 0);
        } catch (AccessDeniedException refused) {
            if (endSegmentFollows(file, blob, key, storedBytes, sequence)) {
                throw SegmentStoreException.of(SegmentStoreException.Reason.BUSY, refused);
            }
            throw refused;
        }
    }

    /**
     * Only a file with no chunk recorded yet is made; a file that has chunks exists, and when it does not it was removed after the plan of this request, so no new empty file without
     * a record is made.
     */
    private FileChannel openForWriting(Path file, boolean mayCreate) throws IOException {
        if (mayCreate) {
            return files.openReadWrite(file);
        }
        try {
            return files.openExistingReadWrite(file);
        } catch (NoSuchFileException missing) {
            throw SegmentStoreException.corrupted("file-missing", missing);
        }
    }

    /** Whether exactly the end segment of number {@code sequence} follows {@code storedBytes}: the file is closed. Reads only. */
    private boolean endSegmentFollows(Path file, Blob blob, SecretKey key, long storedBytes, long sequence) throws IOException {
        try (FileChannel probe = files.openRead(file)) {
            return probe.size() - storedBytes == SegmentCipher.OVERHEAD && isEndMark(probe, storedBytes, blob, key, sequence);
        }
    }

    private boolean isEndMark(FileChannel channel, long from, Blob blob, SecretKey key, long sequence) throws IOException {
        ByteBuffer tail = ByteBuffer.wrap(SegmentFiles.readFully(channel, from, SegmentCipher.OVERHEAD));
        if (tail.getInt() != SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES) {
            return false;
        }
        byte[] body = new byte[tail.remaining()];
        tail.get(body);
        try {
            return openSegment(key, blob.aadPrefix(), sequence, true, body).length == 0;
        } catch (SegmentStoreException notTheEndMark) {
            // a tail of the size of the end mark that does not open as the end mark is a chunk that was not recorded
            return false;
        }
    }

    /**
     * Whether the tail {@code [from, size)} is what a write of a segment of at most {@code longest} bytes left that was stopped halfway: it ends inside the length of the segment, or
     * its length is one that a segment can have and more than what follows it, or it is nothing but zeros.
     */
    private static boolean isTorn(FileChannel channel, long from, long size, int longest) throws IOException {
        long tailLength = size - from;
        if (tailLength > longest) {
            return false;
        }
        if (tailLength < SegmentCipher.LENGTH_BYTES) {
            return true;
        }
        ByteBuffer tail = ByteBuffer.wrap(SegmentFiles.readFully(channel, from, (int) tailLength));
        int following = tail.getInt(0);
        return following >= SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES && following <= longest - SegmentCipher.LENGTH_BYTES
                ? following > tailLength - SegmentCipher.LENGTH_BYTES
                : tail.equals(ByteBuffer.allocate((int) tailLength));
    }

    private void requireSameTail(FileChannel channel, long from, long size, Blob blob, SecretKey key, long sequence, byte[] chunkSha256) throws IOException {
        long tailLength = size - from;
        if (tailLength > maxSegment()) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT);
        }
        ByteBuffer tail = ByteBuffer.wrap(SegmentFiles.readFully(channel, from, (int) tailLength));
        int length = tail.getInt();
        if (length != tail.remaining()) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT);
        }
        byte[] body = new byte[length];
        tail.get(body);
        byte[] plain;
        try {
            plain = openSegment(key, blob.aadPrefix(), sequence, false, body);
        } catch (SegmentStoreException notThisChunk) {
            // a tail that does not open with the number of this chunk is the segment of another chunk (or damaged): a conflict
            throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT, notThisChunk);
        }
        if (!MessageDigest.isEqual(sha256().digest(plain), chunkSha256)) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.CHUNK_CONFLICT);
        }
    }

    /** The plain bytes of the segments {@code 0 .. count - 1} that fill {@code [0, limit)}: their number and their SHA-256. */
    private record Walked(long plainBytes, byte[] sha256) {
    }

    private Walked walk(FileChannel channel, long limit, long count, Blob blob, SecretKey key) throws IOException {
        byte[] prefix = blob.aadPrefix();
        MessageDigest digest = sha256();
        long position = 0;
        long plainBytes = 0;
        for (long index = 0; index < count; index++) {
            byte[] body = readBody(channel, position, limit);
            byte[] plain = openSegment(key, prefix, index, false, body);
            digest.update(plain);
            plainBytes += plain.length;
            position += SegmentCipher.LENGTH_BYTES + body.length;
        }
        if (position != limit) {
            throw SegmentStoreException.corrupted(null);
        }
        return new Walked(plainBytes, digest.digest());
    }

    private static void requireDeclared(Walked walked, long declaredSize, byte[] declaredSha256) {
        if (walked.plainBytes() < declaredSize) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.SHORT, walked.plainBytes(), declaredSize);
        }
        if (walked.plainBytes() != declaredSize) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.SIZE_MISMATCH, walked.plainBytes(), declaredSize);
        }
        if (!MessageDigest.isEqual(walked.sha256(), declaredSha256)) {
            throw SegmentStoreException.of(SegmentStoreException.Reason.HASH_MISMATCH);
        }
    }

    private byte[] openSegment(SecretKey key, byte[] prefix, long number, boolean last, byte[] body) {
        try {
            return cipher.open(key, prefix, number, last, body);
        } catch (SegmentException failure) {
            throw SegmentStoreException.corrupted(failure.reason(), failure);
        }
    }

    private static void requireEmpty(byte[] endMark) {
        if (endMark.length != 0) {
            throw SegmentStoreException.corrupted(null);
        }
    }

    private byte[] readBody(FileChannel channel, long position, long limit) throws IOException {
        return SegmentFiles.readSegment(channel, position, limit, options.maxPlainBytes());
    }

    private List<StoredFile> filesOf(Path folder) throws IOException {
        List<StoredFile> found = new ArrayList<>();
        try (Stream<Path> entries = Files.list(folder)) {
            for (Path entry : entries.toList()) {
                PathGuards.attributesIfPresent(entry, LinkOption.NOFOLLOW_LINKS).filter(BasicFileAttributes::isRegularFile)
                        .ifPresent(file -> found.add(new StoredFile(nameOf(folder), nameOf(entry), file.lastModifiedTime().toInstant())));
            }
        }
        return found;
    }

    /**
     * Moves a file to a name that is free. {@code ATOMIC_MOVE} is not asked for, because it replaces an existing file; without it Windows refuses a taken name in the rename itself,
     * and a POSIX system looks at the name and then renames. A name is the random key of one file, so a second file comes to it only by a repeat of the same move, which the
     * caller does not make in parallel.
     */
    private static void move(Path from, Path to) throws IOException {
        OwnFiles.requireOwnFolder(from);
        OwnFiles.requireOwnFolder(to);
        // a name that cannot be looked at is not taken for a free one: the move would replace what stands there
        if (isPresent(to)) {
            throw new FileAlreadyExistsException(to.toString());
        }
        Files.move(from, to);
    }
}
