// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.ChecksumManifest;
import io.github.jaeseongs95.commons.files.ChecksumMismatchException;
import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * The one way a content of unknown origin, such as a download, lands in a file: it is written to a new file in the folder of the target, which is pinned
 * ({@link PinnedDirectory}), and takes the name of the target in one step once it is written in full. A failure leaves the target as it was and no draft behind.
 *
 * <p>{@link #open} refuses a target before the caller asks for the content. A content has no size limit here: a caller that has one checks it ({@link #writeVerified}, or a stream
 * that ends at it).
 *
 * <p>A failure to read the content is passed on as it is; a failure of the target is a {@link TargetWriteException}.
 */
public final class FileLanding implements AutoCloseable {

    private static final int BUFFER_BYTES = 65_536;
    private static final Pattern DIGEST = Pattern.compile("[0-9a-fA-F]{64}");

    private final PinnedDirectory folder;
    private final String name;
    private final NewFile file;

    private FileLanding(PinnedDirectory folder, String name, NewFile file) {
        this.folder = folder;
        this.name = name;
        this.file = file;
    }

    /**
     * Pins the folder of {@code target} and refuses a target that cannot be written.
     *
     * @param target the file to write; its folder must exist and neither it nor a folder above it may be a link
     * @param file who may read the new file, and what it may take the place of
     * @return the landing, which the caller closes
     * @throws TargetWriteException when the path is not a plain file path ({@link PathGuards#userPath}), its folder is missing or reached through a link, or what stands at the
     *     target may not be replaced: anything but a regular file, or anything at all when {@code file} replaces {@linkplain AtomicFiles.Existing#NOTHING nothing}
     */
    public static FileLanding open(Path target, NewFile file) throws TargetWriteException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(file, "file");
        String name = targetName(target);
        Path parent = target.toAbsolutePath().getParent();
        if (parent == null) {
            throw new TargetWriteException("the target has no folder", null);
        }
        PinnedDirectory folder = pin(parent);
        try {
            requireReplaceable(folder, name, file.existing());
        } catch (TargetWriteException refused) {
            try {
                folder.close();
            } catch (IOException failure) {
                refused.addSuppressed(failure);
            }
            throw refused;
        }
        return new FileLanding(folder, name, file);
    }

    /**
     * Writes the whole of {@code content} and puts it in place.
     *
     * @param content what the file holds; it is not closed
     * @throws TargetWriteException when the file cannot be written or put into place
     * @throws IOException when {@code content} cannot be read, which is passed on as it is
     */
    public void write(InputStream content) throws IOException {
        land(Objects.requireNonNull(content, "content"), Long.MAX_VALUE, null);
    }

    /**
     * Writes {@code content} and puts it in place only when it has exactly {@code size} bytes with the SHA-256 {@code sha256}. Reading stops with the first byte past the size.
     *
     * @param content what the file holds; it is not closed
     * @param size the number of bytes the content must have
     * @param sha256 the digest it must have, in 64 hex digits
     * @throws IllegalArgumentException when {@code size} is negative or {@code sha256} is no digest
     * @throws ChecksumMismatchException when the content has another size or digest
     * @throws TargetWriteException when the file cannot be written or put into place
     * @throws IOException when {@code content} cannot be read, which is passed on as it is
     */
    public void writeVerified(InputStream content, long size, String sha256) throws IOException {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(sha256, "sha256");
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative");
        }
        if (!DIGEST.matcher(sha256).matches()) {
            throw new IllegalArgumentException("sha256 must be 64 hex digits");
        }
        land(content, size, sha256.toLowerCase(Locale.ROOT));
    }

    /** Releases the folder. */
    @Override
    public void close() throws TargetWriteException {
        try {
            folder.close();
        } catch (IOException failure) {
            throw new TargetWriteException("the folder of the target could not be released", failure);
        }
    }

    private void land(InputStream content, long size, @Nullable String sha256) throws IOException {
        Source source = new Source(content);
        try {
            folder.writeAtomic(name, file, out -> source.copyTo(out, name, size, sha256));
        } catch (TargetWriteException failure) {
            throw failure;
        } catch (IOException failure) {
            if (source.failed(failure)) {
                throw failure;
            }
            throw new TargetWriteException("the file could not be written or put into place", failure);
        }
    }

    /** The content on its way into the file; it remembers the failures that are the content's and not the target's. */
    private static final class Source {

        private final InputStream in;
        private @Nullable IOException failure;

        Source(InputStream in) {
            this.in = in;
        }

        boolean failed(IOException thrown) {
            return thrown == failure;
        }

        void copyTo(OutputStream out, String name, long size, @Nullable String sha256) throws IOException {
            MessageDigest digest = sha256 == null ? null : sha256Digest();
            byte[] buffer = new byte[BUFFER_BYTES];
            long total = 0;
            for (int read = read(buffer); read >= 0; read = read(buffer)) {
                total += read;
                if (total > size) {
                    throw remembered(new ChecksumMismatchException("size mismatch for " + name));
                }
                if (digest != null) {
                    digest.update(buffer, 0, read);
                }
                try {
                    out.write(buffer, 0, read);
                } catch (IOException writeFailure) {
                    throw new TargetWriteException("the file could not be written", writeFailure);
                }
            }
            if (digest != null) {
                if (total != size) {
                    throw remembered(new ChecksumMismatchException("size mismatch for " + name));
                }
                try {
                    ChecksumManifest.verifyDigest(name, HexFormat.of().formatHex(digest.digest()), sha256);
                } catch (IOException mismatch) {
                    throw remembered(mismatch);
                }
            }
        }

        private int read(byte[] buffer) throws IOException {
            try {
                return in.read(buffer);
            } catch (IOException readFailure) {
                throw remembered(readFailure);
            }
        }

        private IOException remembered(IOException thrown) {
            failure = thrown;
            return thrown;
        }
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform has SHA-256", impossible);
        }
    }

    /** The plain name of the target; the path as given must be one that a command would accept from a person. */
    private static String targetName(Path target) throws TargetWriteException {
        try {
            PathGuards.userPath(target.toString());
            Path name = target.getFileName();
            return PinnedDirectory.requireChildName(name == null ? null : name.toString());
        } catch (InvalidPathException refused) {
            throw new TargetWriteException("the target is not a plain file path", refused);
        }
    }

    /** Pins the folder of the target; the path is walked as given, so a link before a {@code ..} is seen. */
    private static PinnedDirectory pin(Path parent) throws TargetWriteException {
        try {
            return PinnedDirectory.open(parent);
        } catch (IOException refused) {
            throw new TargetWriteException("the folder of the target is missing or is reached through a link", refused);
        } catch (UnsupportedOperationException unavailable) {
            throw new TargetWriteException("the folder of the target cannot be pinned on this host", unavailable);
        }
    }

    private static void requireReplaceable(PinnedDirectory folder, String name, AtomicFiles.Existing existing) throws TargetWriteException {
        try {
            Path target = folder.path().resolve(name);
            if (existing == AtomicFiles.Existing.NOTHING) {
                if (PathGuards.attributesIfPresent(target, LinkOption.NOFOLLOW_LINKS).isPresent()) {
                    throw new IOException("the target exists");
                }
            } else if (existing == AtomicFiles.Existing.PLAIN_FILE && PathGuards.readPlainIfPresent(target).isPresent() && !folder.isRegularFile(name)) {
                // asked of the pinned folder, which refuses the same files here as when it replaces the target: also one with a second name
                throw new IOException("the target is a folder or a special file");
            } else if (existing == AtomicFiles.Existing.ANY_FILE
                    && PathGuards.attributesIfPresent(target, LinkOption.NOFOLLOW_LINKS).filter(BasicFileAttributes::isDirectory).isPresent()) {
                throw new IOException("the target is a folder");
            }
        } catch (IOException refused) {
            throw new TargetWriteException("the target may not be replaced", refused);
        }
    }
}
