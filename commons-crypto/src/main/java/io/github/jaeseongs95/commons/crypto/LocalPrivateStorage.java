// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Objects;
import java.util.Set;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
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
 *   <li><b>The installation lifecycle control objects</b> ({@link #lifecycleObjects}): the one place that is stricter, because they are the product's own: a folder and a file that it
 *       makes under the home. The home itself, and the folders above it, are the user's and are not judged (a home that is reached through a link, or that its group may write, is
 *       used). What is judged is what lies below the home: the control folder and the lock file are plain (never a link), are at their canonical path, and keep the access they were
 *       made with.</li>
 * </ul>
 */
public final class LocalPrivateStorage implements PrivateStorage {
    /** The owner that an access list names, once it is known: it is the same for the life of the process. */
    private volatile @Nullable UserPrincipal resolved;

    private final String ownerProbePrefix;

    /**
     * @param ownerProbePrefix the start of the name of the short-lived file that is made to learn the owner of new files where an access list names one
     *     ({@link OwnerOnly#ownerOfNewFiles}); there is no default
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

    /**
     * A stricter, separate contract for the installation lifecycle control objects. It does not
     * change the historical PrivateStorage contract for existing files. The home must
     * already exist; no parent is created here.
     */
    @FunctionalInterface
    public interface LifecycleCheck {
        void check() throws IOException;
    }

    public LifecycleObjects lifecycleObjects(Path home, String directoryName, String fileName) throws IOException {
        return lifecycleObjects(home, directoryName, fileName, () -> { });
    }

    /**
     * The control folder and the lock file under {@code home}, made when they are not there and checked when they are.
     *
     * <p>The home is resolved to its real path once, here: a home that is reached through a link is used, and what is named below is the real path. Nothing about the home is judged
     * (its owner, its permission bits), because the home is the user's and not the product's. The control folder and the file are the product's: they are never a link, they are at their real
     * path, and where the file store has permission bits they keep exactly the modes they were made with; a path that is there with another kind or mode is refused and never changed.
     */
    public LifecycleObjects lifecycleObjects(Path home, String directoryName, String fileName, LifecycleCheck check) throws IOException {
        check.check();
        Path canonicalHome = home.toRealPath();
        plain(canonicalHome, true);
        Kind kind = kindOf(canonicalHome);
        Path directory = canonicalHome.resolve(directoryName);
        check.check();
        UserPrincipal owner = ownerFor(kind, directory);
        check.check();
        createLifecycleObject(directory, true, kind, owner, check, true);
        check.check();
        requireLifecycleObject(directory, true, kind);
        Path file = directory.resolve(fileName);
        check.check();
        createLifecycleObject(file, false, kind, owner, check, true);
        check.check();
        requireLifecycleObject(directory, true, kind);
        check.check();
        requireLifecycleObject(file, false, kind);
        check.check();
        return new LifecycleObjects(canonicalHome, directory, file, kind, owner);
    }

    /** Handle used to revalidate the same private objects around opening and locking. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public final class LifecycleObjects {
        private final Path home;
        private final Path directory;
        @Getter
        private final Path file;
        private final Kind kind;
        private final @Nullable UserPrincipal owner;

        /** Creates one new launch record using the verified lifecycle owner, never changing an existing file. */
        public Object createLaunchRecord(Path record) throws IOException {
            if (!directory.equals(record.getParent()) || !record.getFileName().toString().startsWith("launch-")) {
                throw new IOException("Launch record is outside lifecycle control");
            }
            identities();
            createLifecycleObject(record, false, kind, owner, this::checkIdentities, false);
            return requireLaunchRecord(record);
        }

        /**
         * Creates one new launch record that is whole from the first moment it has its name: the content is written into a draft with the access of the control objects, on the disk, and
         * the draft then gets the name when nothing has it. A command that is cut short leaves a draft, which no reader of the records takes for one.
         */
        public void publishLaunchRecord(Path record, byte[] content) throws IOException {
            if (!directory.equals(record.getParent()) || !record.getFileName().toString().startsWith("launch-")) {
                throw new IOException("Launch record is outside lifecycle control");
            }
            identities();
            Path draft = AtomicFiles.createDraft(record, OwnerOnly.fileAccess(kind, owner));
            try {
                Files.write(draft, content, StandardOpenOption.WRITE, StandardOpenOption.SYNC);
            } catch (IOException | RuntimeException unwritten) {
                Files.deleteIfExists(draft);
                throw unwritten;
            }
            if (!AtomicFiles.createNew(draft, record)) {
                throw new FileAlreadyExistsException(record.toString());
            }
            requireLaunchRecord(record);
        }

        private void checkIdentities() throws IOException {
            identities();
        }

        /** Validates one launch record in the private lifecycle directory. */
        public Object requireLaunchRecord(Path record) throws IOException {
            if (!directory.equals(record.getParent()) || !record.getFileName().toString().startsWith("launch-")) {
                throw new IOException("Launch record is outside lifecycle control");
            }
            identities();
            return requireLifecycleObject(record, false, kind);
        }

        /**
         * What the control objects are now: the real path of the home, of the control folder and of the file, each after it has been checked. The value of an object is its real path on
         * every operating system, so two readings are equal when the object is still at the same place and still passes the checks; no file key is compared (a Windows JDK has none).
         */
        public Object[] identities() throws IOException {
            plain(home, true);
            if (!home.toRealPath().equals(home)) {
                throw new IOException("Home is no longer at its real path: " + home);
            }
            return new Object[] {home, requireLifecycleObject(directory, true, kind), requireLifecycleObject(file, false, kind)};
        }
    }

    private void createLifecycleObject(Path path, boolean directory, Kind kind, @Nullable UserPrincipal owner, LifecycleCheck check, boolean allowExisting) throws IOException {
        FileAttribute<?> attribute = directory ? OwnerOnly.folderAccess(kind, owner) : OwnerOnly.fileAccess(kind, owner);
        check.check();
        try {
            if (directory) {
                Files.createDirectory(path, attribute);
            } else {
                Files.createFile(path, attribute);
            }
        } catch (FileAlreadyExistsException concurrent) {
            if (!allowExisting) throw concurrent;
            // Only an existing control object is retried, and it must pass the same checks below. Never change an object merely found at this path.
        }
        check.check();
    }

    /** What an existing control object must be: plain (never a link), at its real path, and where permission bits are offered exactly as private as it was made. Returns its real path. */
    private static Object requireLifecycleObject(Path path, boolean directory, Kind kind) throws IOException {
        plain(path, directory);
        if (!path.toRealPath().equals(path)) {
            throw new IOException("Control object is not at its real path: " + path);
        }
        if (kind == Kind.POSIX) {
            Set<PosixFilePermission> expected = PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------");
            if (!Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS).permissions().equals(expected)) {
                throw new IOException("Control object permissions are not private: " + path);
            }
        } else {
            AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) throw new IOException("ACL unavailable: " + path);
            // The whole PC is trusted. An inherited SYSTEM or administrator ACE is not evidence of an unsafe cooperative lock.
            // Reading the ACL detects an unavailable view, but is not an effective-access or isolation proof.
            // FileChannel.open and tryLock check that this process can actually lock it.
            view.getAcl();
        }
        return path;
    }

    private static void plain(Path path, boolean directory) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || (directory ? !attributes.isDirectory() : !attributes.isRegularFile())) {
            throw new IOException("Unexpected lifecycle object type: " + path);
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
     * folder this call is about to create in ({@link OwnerOnly#ownerOfNewFiles}); resolved once. Permission bits name no account, so a file store that has them is never asked. When
     * no folder of the path exists the owner is not known: PRIVATE_STORAGE_USER_UNKNOWN, and nothing is created.
     */
    private @Nullable UserPrincipal ownerFor(Kind kind, Path path) throws IOException {
        if (kind != Kind.ACL) {
            return null;
        }
        UserPrincipal known = resolved;
        if (known != null) {
            return known;
        }
        try {
            UserPrincipal principal = OwnerOnly.ownerOfNewFiles(path, ownerProbePrefix);
            resolved = principal;
            return principal;
        } catch (OwnerOnly.OwnerUnknownException unknown) {
            throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_USER_UNKNOWN, path, unknown);
        }
    }

    private static SecretStorageException refusal(SecretStorageFailure reason, Path path) {
        return new SecretStorageException(reason, path);
    }
}
