// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathGuards;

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
    private final boolean strict;

    /**
     * Creates a local private storage implementation with the default non-strict read/check behavior.
     *
     * @param ownerProbePrefix the start of the name of the short-lived file that is made to learn the owner of new files where an access list names one
     *     ({@link OwnerOnly#ownerOfNewFiles}); at least 3 characters and free of {@code /}, {@code \}, {@code ..}, and NUL
     * @throws NullPointerException when {@code ownerProbePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code ownerProbePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     */
    public LocalPrivateStorage(String ownerProbePrefix) {
        this(ownerProbePrefix, false);
    }

    /**
     * Creates a local private storage implementation, optionally enforcing owner-only checks ({@link OwnerOnly}) on reads and folder checks.
     *
     * @param ownerProbePrefix the start of the name of the short-lived probe file; at least 3 characters and free of {@code /}, {@code \}, {@code ..}, and NUL
     * @param strict when {@code true}, {@link #requireSafeFolder(Path)} and {@link #readSecret(Path)} enforce {@link OwnerOnly} verification (refusing links and other-account access)
     * @throws NullPointerException when {@code ownerProbePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code ownerProbePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     */
    public LocalPrivateStorage(String ownerProbePrefix, boolean strict) {
        this.ownerProbePrefix = validateProbePrefix(ownerProbePrefix);
        this.strict = strict;
    }

    /**
     * Creates a local private storage implementation that enforces {@link OwnerOnly} checks on {@link #requireSafeFolder(Path)} and {@link #readSecret(Path)}.
     *
     * @param ownerProbePrefix the start of the name of the short-lived probe file; at least 3 characters and free of {@code /}, {@code \}, {@code ..}, and NUL
     * @return a strict {@code LocalPrivateStorage}
     * @throws NullPointerException when {@code ownerProbePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code ownerProbePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     */
    public static LocalPrivateStorage strict(String ownerProbePrefix) {
        return new LocalPrivateStorage(ownerProbePrefix, true);
    }

    private static String validateProbePrefix(String probeFilePrefix) {
        Objects.requireNonNull(probeFilePrefix, "ownerProbePrefix");
        if (probeFilePrefix.length() < 3) {
            throw new IllegalArgumentException("ownerProbePrefix must be at least 3 characters");
        }
        if (probeFilePrefix.indexOf('/') >= 0
                || probeFilePrefix.indexOf('\\') >= 0
                || probeFilePrefix.contains("..")
                || probeFilePrefix.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("ownerProbePrefix must not contain '/', '\\', '..', or NUL");
        }
        return probeFilePrefix;
    }

    @Override
    public void createFolder(Path folder) throws IOException {
        Path absolute = folder.toAbsolutePath();
        Files.createDirectories(absolute, access(absolute, true));
    }

    @Override
    public void createFile(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Files.createFile(absolute, access(absolute, false));
    }

    @Override
    public Path createDraft(Path target) throws IOException {
        Path absolute = target.toAbsolutePath();
        return AtomicFiles.createDraft(absolute, access(absolute, false));
    }

    @Override
    public void requireSafeFolder(Path folder) throws IOException {
        Objects.requireNonNull(folder, "folder");
        if (strict) {
            requireOwnerOnly(folder, true);
            return;
        }
        requireFolder(folder);
    }

    @Override
    public SecretValue readSecret(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        BasicFileAttributes attributes;
        if (strict) {
            requireOwnerOnly(file, false);
            attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isRegularFile()) {
                throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
            }
        } else {
            attributes = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attributes.isRegularFile()) {
                throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
            }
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

    /** The plain folder or file at the path is its owner's alone, after the access of others is taken away where this user owns it. */
    private void requireOwnerOnly(Path path, boolean directory) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (PathGuards.isLinkOrReparse(attributes) || (directory ? !attributes.isDirectory() : !attributes.isRegularFile())) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, path);
        }
        if (FileKind.of(path).isEmpty()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, path);
        }
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(directory ? path.resolve(ownerProbePrefix) : path, ownerProbePrefix);
        try {
            new OwnerOnly(AccessPolicy.ownedBy(owner)).repair(path);
        } catch (ExposedPathException exposed) {
            SecretStorageFailure failure = exposed.exposures().equals(List.of(new Exposure.Unprotectable()))
                    ? SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED
                    : SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN;
            throw new SecretStorageException(failure, path, exposed);
        }
    }

    private static void requireFolder(Path folder) throws IOException {
        if (!Files.readAttributes(folder, BasicFileAttributes.class).isDirectory()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, folder);
        }
    }

    /** The creation attributes of a private folder or file at the path, by what the file store of the path (or of the nearest folder above it) offers. */
    private FileAttribute<?>[] access(Path path, boolean directory) throws IOException {
        FileKind kind = FileKind.of(path).orElseThrow(() -> refusal(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, path));
        UserPrincipal owner = ownerFor(kind, path);
        AccessPolicy policy = owner == null ? new AccessPolicy(Set.of(), Set.of(), Set.of()) : AccessPolicy.ownedBy(owner);
        return new OwnerOnly(policy).creation(path, directory);
    }

    /**
     * The principal an access list names as the owner: the owner the file system gives to a file this process creates in the nearest folder of the path that exists, which is the
     * folder this call is about to create in ({@link OwnerOnly#ownerOfNewFiles}); cached per {@link FileSystem}. Permission bits name no account, so a file store that has them is
     * never asked. When no folder of the path exists the owner is not known: {@code PRIVATE_STORAGE_USER_UNKNOWN}, and nothing is created.
     */
    private @Nullable UserPrincipal ownerFor(FileKind kind, Path path) throws IOException {
        if (kind != FileKind.ACL) {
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
