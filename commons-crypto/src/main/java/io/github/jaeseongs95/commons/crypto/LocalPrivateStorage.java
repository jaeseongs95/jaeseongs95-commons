// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.OwnerOnly.Kind;

/**
 * The {@link PrivateStorage} of the local file system. It trusts the whole PC: one user, and another OS account of the same PC is not defended against, so nothing here is
 * made to keep one out. What it does:
 * <ul>
 *   <li><b>Creating</b>: a folder or a file is private to its owner from its first instant, with the access it keeps given in the creating call (not narrowed afterward), by what the
 *       file store offers ({@link OwnerOnly}). A file store with permission bits ({@code posix} view) gets {@code rwx------} for a folder and {@code rw-------} for a file. A file store
 *       with an access list ({@code acl} view, NTFS) gets a list with no inheritance from this call: full control for the owner, which is the owner the file system gives to a file this
 *       process creates there (no account is looked up by name). A file store with neither is refused ({@code PRIVATE_STORAGE_UNSUPPORTED}): the access of what is made cannot be stated
 *       there.</li>
 *   <li><b>Reading and checking what exists</b>: the path must be a regular file (a folder where a folder is required) and a secret file must have at least one byte. The permission
 *       bits, the access list, the owner and links are not looked at: a link is followed, and a path that the group, others or another account may use is read.</li>
 * </ul>
 */
public final class LocalPrivateStorage implements PrivateStorage {
    /** The owner that an access list names, cached per file system so custom or test file systems stay isolated and collectable. */
    private final Map<FileSystem, UserPrincipal> resolvedOwners = new WeakHashMap<>();

    private final String ownerProbePrefix;

    /**
     * Creates a local private storage implementation.
     *
     * @param ownerProbePrefix the start of the name of the short-lived file that is made to learn the owner of new files where an access list names one
     *     ({@link OwnerOnly#ownerOfNewFiles}); there is no default
     * @throws NullPointerException when {@code ownerProbePrefix} is {@code null}
     */
    public LocalPrivateStorage(String ownerProbePrefix) {
        this.ownerProbePrefix = Objects.requireNonNull(ownerProbePrefix, "ownerProbePrefix");
    }

    @Override
    public void createFolder(Path folder) throws IOException {
        Path absolute = folder.toAbsolutePath();
        Kind kind = kindOf(absolute);
        Files.createDirectories(absolute, OwnerOnly.folderAccess(kind, ownerFor(kind, absolute)));
    }

    @Override
    public void createFile(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Kind kind = kindOf(absolute);
        Files.createFile(absolute, OwnerOnly.fileAccess(kind, ownerFor(kind, absolute)));
    }

    @Override
    public Path createDraft(Path target) throws IOException {
        Path absolute = target.toAbsolutePath();
        Kind kind = kindOf(absolute);
        return AtomicFiles.createDraft(absolute, OwnerOnly.fileAccess(kind, ownerFor(kind, absolute)));
    }

    @Override
    public void requireSafeFolder(Path folder) throws IOException {
        requireFolder(folder);
    }

    @Override
    public SecretValue readSecret(Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
        if (!attributes.isRegularFile()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
        }
        byte[] bytes = Files.readAllBytes(file);
        try {
            if (bytes.length == 0) {
                throw refusal(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, file);
            }
            return SecretValue.ofBytes(bytes);
        } finally {
            SecretValue.clear(bytes);
        }
    }

    private static void requireFolder(Path folder) throws IOException {
        if (!Files.readAttributes(folder, BasicFileAttributes.class).isDirectory()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, folder);
        }
    }

    /** What the file store of the path (or of the nearest folder above it that exists) offers to say who may use a path: permission bits first, then an access list. */
    private static Kind kindOf(Path path) throws IOException {
        return OwnerOnly.kindOf(path).orElseThrow(() -> refusal(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, path));
    }

    /**
     * The principal an access list names as the owner: the owner the file system gives to a file this process creates in the nearest folder of the path that exists, which is the
     * folder this call is about to create in ({@link OwnerOnly#ownerOfNewFiles}); cached per {@link FileSystem}. Permission bits name no account, so a file store that has them is
     * never asked. When no folder of the path exists the owner is not known: {@code PRIVATE_STORAGE_USER_UNKNOWN}, and nothing is created.
     */
    private @Nullable UserPrincipal ownerFor(Kind kind, Path path) throws IOException {
        if (kind != Kind.ACL) {
            return null;
        }
        FileSystem fileSystem = path.getFileSystem();
        synchronized (resolvedOwners) {
            UserPrincipal known = resolvedOwners.get(fileSystem);
            if (known != null) {
                return known;
            }
        }
        try {
            UserPrincipal principal = OwnerOnly.ownerOfNewFiles(path, ownerProbePrefix);
            synchronized (resolvedOwners) {
                UserPrincipal existing = resolvedOwners.putIfAbsent(fileSystem, principal);
                return existing != null ? existing : principal;
            }
        } catch (OwnerOnly.OwnerUnknownException unknown) {
            throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_USER_UNKNOWN, path, unknown);
        }
    }

    private static SecretStorageException refusal(SecretStorageFailure reason, Path path) {
        return new SecretStorageException(reason, path);
    }
}
