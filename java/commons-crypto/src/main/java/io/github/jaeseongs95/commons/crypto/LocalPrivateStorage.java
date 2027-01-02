// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * The {@link PrivateStorage} of the local file system. Who may use a secret is the caller's {@link PathProtection}; this class looks no account up and names none. What it does:
 * <ul>
 *   <li><b>Creating and writing</b>: a folder or a file is created with the protection's attributes in the creating call and its protection is then made certain
 *       ({@link PathProtection#settleNew}), before a byte of a secret is written. Missing folders are made one level at a time, each one settled; a folder that exists is left as it
 *       is. A volume that cannot be protected is refused ({@code PRIVATE_STORAGE_UNSUPPORTED}).</li>
 *   <li><b>Reading and checking what exists</b>: by the {@link ReadCheck} of the storage. Neither level changes anything: taking access away is {@link #repair}, which the caller asks
 *       for on its own.</li>
 *   <li><b>Size</b>: a secret file is read and written up to the storage's limit ({@code PRIVATE_STORAGE_TOO_LARGE}).</li>
 * </ul>
 * Content is kept byte for byte: nothing is trimmed, decoded or added.
 */
public final class LocalPrivateStorage implements PrivateStorage {

    /** What is looked at before a secret that exists is used. */
    public enum ReadCheck {
        /**
         * The path and every folder above it must be no link, and the protection must find no exposure in the path: the file of a secret that is read, the folder that is required and
         * the folder a secret is written into. What is open to more than allowed is refused with the exposures as the reason, and is left as it is.
         */
        REFUSE,
        /**
         * For a caller that trusts everyone who can reach the place: only the kind of the path is looked at. A link is followed, and a path that other accounts may use is used.
         */
        NONE
    }

    private final PathProtection protection;
    private final ReadCheck check;
    private final int maxBytes;
    private final PathGuards.FileKeys keys;

    /**
     * Creates a storage of secrets.
     *
     * @param protection who may use what is created, and what counts as exposed in what exists; its owners include the account this process runs as
     * @param check what is looked at before an existing path is used
     * @param maxBytes the most bytes of a secret file, at least 1
     * @param keys what tells one file from another while a secret is read with {@link ReadCheck#REFUSE}; a file of which it tells nothing is not read. The JDK gives no identity
     *             on some hosts, so the caller supplies the one of its platform
     * @throws NullPointerException when {@code protection}, {@code check} or {@code keys} is {@code null}
     * @throws IllegalArgumentException when {@code maxBytes} is less than 1
     */
    public LocalPrivateStorage(PathProtection protection, ReadCheck check, int maxBytes, PathGuards.FileKeys keys) {
        this.protection = Objects.requireNonNull(protection, "protection");
        this.check = Objects.requireNonNull(check, "check");
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be at least 1");
        }
        this.maxBytes = maxBytes;
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    @Override
    public void createFolder(Path folder) throws IOException {
        Path absolute = folder.toAbsolutePath();
        Deque<Path> missing = new ArrayDeque<>();
        for (Path level = absolute; level != null && !Files.isDirectory(level); level = level.getParent()) {
            missing.push(level);
        }
        if (missing.isEmpty()) {
            return;
        }
        creation(absolute, true); // a volume that cannot be protected is refused under the name of the folder asked for
        for (Path level : missing) {
            try {
                Files.createDirectory(level, creation(level, true));
            } catch (FileAlreadyExistsException taken) {
                if (Files.isDirectory(level)) {
                    continue; // another creator made it: it is a folder that exists
                }
                throw taken;
            }
            settle(level);
        }
    }

    @Override
    public void createFile(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Files.createFile(absolute, creation(absolute, false));
        settle(absolute);
    }

    @Override
    public Path createDraft(Path target) throws IOException {
        Path absolute = target.toAbsolutePath();
        Path draft = AtomicFiles.createDraft(absolute, creation(absolute, false));
        settle(draft);
        return draft;
    }

    @Override
    public void requireSafeFolder(Path folder) throws IOException {
        Objects.requireNonNull(folder, "folder");
        BasicFileAttributes attributes = check == ReadCheck.REFUSE ? plainAttributes(folder) : Files.readAttributes(folder, BasicFileAttributes.class);
        if (!attributes.isDirectory()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, folder);
        }
        if (check == ReadCheck.REFUSE) {
            requireNoExposure(folder, true);
        }
    }

    @Override
    public SecretValue readSecret(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        byte[] bytes = check == ReadCheck.REFUSE ? readRefusingExposure(file) : readAsItIs(file);
        try {
            if (bytes.length == 0) {
                throw refusal(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, file);
            }
            return SecretValue.ofBytes(bytes);
        } finally {
            SecretValue.clear(bytes);
        }
    }

    @Override
    public void writeSecret(Path file, byte[] content, AtomicFiles.Existing existing) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(existing, "existing");
        if (content.length == 0) {
            throw new IllegalArgumentException("A secret has at least one byte");
        }
        if (content.length > maxBytes) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE, file);
        }
        Path target = AtomicFiles.requireTargetFile(file);
        if (check == ReadCheck.REFUSE) {
            requireSafeFolder(Objects.requireNonNull(target.getParent(), "folder"));
        }
        try {
            AtomicFiles.write(target, content, protection, existing, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE);
        } catch (ExposedPathException exposed) {
            throw refusal(file, exposed);
        }
    }

    /**
     * Takes away what the protection finds open in an existing folder or file ({@link PathProtection#repair}). No other call of this class does so.
     *
     * @param path the folder or file to fix
     * @param directory whether it is meant to be a folder; a file otherwise
     * @return what was removed
     * @throws SecretStorageException when the path is a link or of the other kind, or something stays open
     * @throws IOException when the path is not there or its access cannot be read or written
     */
    public PathProtection.Settlement repair(Path path, boolean directory) throws IOException {
        Objects.requireNonNull(path, "path");
        try {
            return protection.repair(path, directory);
        } catch (PathGuards.LinkException link) {
            throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, path, link);
        } catch (ExposedPathException exposed) {
            throw refusal(path, exposed);
        }
    }

    private byte[] readRefusingExposure(Path file) throws IOException {
        BasicFileAttributes attributes = plainAttributes(file);
        if (!attributes.isRegularFile()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
        }
        requireNoExposure(file, false);
        if (attributes.size() > maxBytes) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE, file);
        }
        try {
            // The file is opened without following a link and looked at again, so what took its place after the checks above is not read through.
            return PathGuards.readPlainFile(file, maxBytes, keys);
        } catch (PathGuards.LinkException link) {
            throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file, link);
        }
    }

    private byte[] readAsItIs(Path file) throws IOException {
        if (!Files.readAttributes(file, BasicFileAttributes.class).isRegularFile()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
        }
        byte[] bytes;
        try (InputStream in = Files.newInputStream(file)) {
            bytes = in.readNBytes((int) Math.min(maxBytes + 1L, Integer.MAX_VALUE));
        }
        if (bytes.length > maxBytes) {
            SecretValue.clear(bytes);
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE, file);
        }
        return bytes;
    }

    /** The attributes of a path that is no link and has no link above it. */
    private static BasicFileAttributes plainAttributes(Path path) throws IOException {
        try {
            PathGuards.requireNoLinkAncestors(path);
            return PathGuards.requireNotLink(path);
        } catch (PathGuards.LinkException link) {
            throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, path, link);
        }
    }

    private void requireNoExposure(Path path, boolean directory) throws IOException {
        List<Exposure> found = protection.inspect(path, directory);
        if (!found.isEmpty()) {
            throw refusal(path, new ExposedPathException(path, found));
        }
    }

    private FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
        try {
            return protection.creation(path, directory);
        } catch (ExposedPathException exposed) {
            throw refusal(path, exposed);
        }
    }

    /** Makes certain the protection of what this call has just made; what cannot be protected is removed again. */
    private void settle(Path justMade) throws IOException {
        boolean settled = false;
        try {
            protection.settleNew(justMade);
            settled = true;
        } catch (ExposedPathException exposed) {
            throw refusal(justMade, exposed);
        } finally {
            if (!settled) {
                Files.deleteIfExists(justMade);
            }
        }
    }

    private static SecretStorageException refusal(Path path, ExposedPathException exposed) {
        List<Exposure> found = exposed.exposures();
        SecretStorageFailure failure = SecretStorageFailure.PRIVATE_STORAGE_EXPOSED;
        if (found.stream().anyMatch(Exposure.Unprotectable.class::isInstance)) {
            failure = SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED;
        } else if (found.stream().anyMatch(Exposure.WrongKind.class::isInstance)) {
            failure = SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN;
        } else if (found.stream().anyMatch(Exposure.NotOwner.class::isInstance)) {
            failure = SecretStorageFailure.PRIVATE_STORAGE_NOT_OWNED;
        }
        return new SecretStorageException(failure, path, exposed);
    }

    private static SecretStorageException refusal(SecretStorageFailure reason, Path path) {
        return new SecretStorageException(reason, path);
    }
}
