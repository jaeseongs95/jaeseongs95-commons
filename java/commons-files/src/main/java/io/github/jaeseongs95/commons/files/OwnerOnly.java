// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The one place that says what "a folder or a file that only its owner may use" is made of, for every operating system. It decides by what the file store of the path offers and not by the name
 * of the operating system: permission bits ({@code posix} view, {@code rwx------} for a folder and {@code rw-------} for a file) or an access list ({@code acl} view): full control for the
 * owner. Both are the attribute that a create call takes, so the folder or file is private from its first instant and nothing is narrowed afterward.
 *
 * <p>The owner an access list names is the one the file system gives to a file this process creates ({@link #ownerOfNewFiles}). That is what the JDK offers on every system without
 * reading an access token or looking an account up by a name that a localized system spells differently. No account is composed and none is searched for by name.
 *
 * <p>{@link #requireFolder} and {@link #requireFile} say what a folder or a file that holds a secret must be each time it is read or written, and not only when it was made: plain
 * (no link of any kind), owned by the user of this process, and open to nobody else. They read with the JDK's attribute views and decide by which view the file has, never by the
 * operating system's name. A path that others may use and that this user owns is set back to the user alone and read again; what is still wrong after that is refused.
 *
 * <p><b>Who is allowed.</b> The user alone, on either view. Permission bits: the user as the owner, and no bit for the group or for others; an access list of the POSIX kind shows
 * in the group bits, so it is refused with them. An access list: the user as the owner, an allow entry for nobody but the user, and at least one for the user (a list that grants
 * nothing is also what the JDK reports for a path with no list at all, which everyone may use). The administrative accounts of Windows could use the file anyway, but the JDK gives
 * no way to tell them from another account without looking a localized name up, so their entries are removed with the rest. What this does not see: an access list that a file system
 * keeps beside its permission bits and does not fold into them.
 *
 * <p>The user is the owner the file system gives to a file this process creates in the folder, which needs no account to be looked up by name. A process of the same user can read
 * what is kept there; nothing of this class stops that.
 *
 * <p>Both ways of learning the owner make a short-lived probe file. The caller names the start of its name.
 */
public final class OwnerOnly {
    private OwnerOnly() {
    }

    /** The means a file store has to say who may use a path. */
    public enum Kind {
        /** Permission bits. */
        POSIX,
        /** An access list. */
        ACL
    }

    /** The probe could not be made because no folder of the path exists, so the owner of a new file cannot be learnt. */
    public static final class OwnerUnknownException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        OwnerUnknownException(Path path) {
            super("No folder of the path exists to learn the owner of a new file from: " + path);
        }
    }

    /** What is wrong with a path. */
    public enum Problem {
        /** A symbolic link, a junction or another reparse point. */
        LINK,
        /** A folder where a file is expected, or a file where a folder is. */
        WRONG_KIND,
        /** Another account owns it (or this user may not create a file in the folder). */
        NOT_OWNER,
        /** Another account has access to it, or the list that says who has is empty. */
        OTHER_ACCESS,
        /** The file system says nothing about who may use a path. */
        UNSUPPORTED
    }

    /** A path that must not be used. The message identifies the problem and the refused path. */
    public static final class RefusedException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        /** What is wrong with the refused path. */
        private final Problem problem;

        private RefusedException(Problem problem, Path path, @Nullable Throwable cause) {
            super("Path refused (" + problem + "): " + path, cause);
            this.problem = problem;
        }

        /**
         * Returns the structured reason why the path was refused.
         *
         * @return the {@link Problem} describing the refusal
         */
        public Problem problem() {
            return problem;
        }
    }

    private static final String POSIX_VIEW = "posix";
    private static final String ACL_VIEW = "acl";
    private static final System.Logger LOG = System.getLogger(OwnerOnly.class.getName());

    /** The access list as the attribute that a create call takes. */
    private record AclAttribute(List<AclEntry> value) implements FileAttribute<List<AclEntry>> {
        @Override
        public String name() {
            return "acl:acl";
        }
    }

    /**
     * Returns what the file store of {@code path} (or of the nearest existing ancestor above it, climbing past dangling links)
     * offers to say who may use a path: permission bits first, then an access list.
     *
     * @param path the path whose file store is inspected
     * @return the access mechanism offered by the file store, or empty when it has neither
     * @throws IOException when the file store cannot be determined
     */
    public static Optional<Kind> kindOf(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        // Absolute: the parent of a relative path of one name is null, which would end the walk before the current folder.
        Path candidate = path.toAbsolutePath();
        while (true) {
            if (Files.exists(candidate) || candidate.getParent() == null) {
                try {
                    FileStore store = Files.getFileStore(candidate);
                    if (store.supportsFileAttributeView(POSIX_VIEW)) {
                        return Optional.of(Kind.POSIX);
                    }
                    if (store.supportsFileAttributeView(ACL_VIEW)) {
                        return Optional.of(Kind.ACL);
                    }
                    return Optional.empty();
                } catch (NoSuchFileException gone) {
                    if (candidate.getParent() == null) {
                        throw gone;
                    }
                }
            }
            candidate = candidate.getParent();
        }
    }

    /**
     * Returns the principal the file system gives as the owner of a file this process creates in the nearest folder of {@code path} that exists (which is the folder the caller is about to
     * create in): an empty probe file is made there, its owner read and the probe deleted. Only an access list needs it; permission bits name no account. For a relative path the folders
     * above it include the current folder and those above that, so the probe may be made, and deleted again, in the current folder.
     *
     * @param path the target path whose nearest existing parent folder is probed
     * @param probeFilePrefix the start of the probe file's name (at least 3 characters; no {@code /}, {@code \}, {@code ..}, or NUL)
     * @return the owner principal assigned to newly created files
     * @throws NullPointerException when {@code path} or {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     * @throws OwnerUnknownException when no folder of the path exists
     * @throws IOException when creating, reading or deleting the probe file fails
     */
    public static UserPrincipal ownerOfNewFiles(Path path, String probeFilePrefix) throws IOException {
        Objects.requireNonNull(path, "path");
        validateProbePrefix(probeFilePrefix);
        Path folder = path.toAbsolutePath().normalize().getParent();
        while (folder != null && !Files.isDirectory(folder)) {
            folder = folder.getParent();
        }
        if (folder == null) {
            throw new OwnerUnknownException(path);
        }
        FileTime before = readModifiedTime(folder);
        Path probe = Files.createTempFile(folder, probeFilePrefix, ".tmp");
        return readProbeOwnerAndClean(probe, folder, before);
    }

    /**
     * Validates a temporary probe file prefix: non-null, at least 3 characters long, and free of path separators ({@code /}, {@code \}), {@code ..}, and NUL.
     *
     * @param probeFilePrefix the candidate probe file prefix
     * @return {@code probeFilePrefix} if valid
     * @throws NullPointerException when {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} violates the prefix constraints
     */
    static String validateProbePrefix(String probeFilePrefix) {
        Objects.requireNonNull(probeFilePrefix, "probeFilePrefix");
        if (probeFilePrefix.length() < 3) {
            throw new IllegalArgumentException("probeFilePrefix must be at least 3 characters");
        }
        if (probeFilePrefix.indexOf('/') >= 0
                || probeFilePrefix.indexOf('\\') >= 0
                || probeFilePrefix.contains("..")
                || probeFilePrefix.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("probeFilePrefix must not contain '/', '\\', '..', or NUL");
        }
        return probeFilePrefix;
    }

    /**
     * Returns the creation attribute for a new private folder: {@code rwx------}, or an access list with full control for {@code owner} that the folder's contents inherit.
     *
     * @param kind the file store's access-control mechanism
     * @param owner the owner of an access list (ignored for permission bits, and may then be {@code null})
     * @return the {@link FileAttribute} to pass when creating the folder
     */
    public static FileAttribute<?> folderAccess(Kind kind, @Nullable UserPrincipal owner) {
        return switch (kind) {
            case POSIX -> PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
            case ACL -> new AclAttribute(List.of(fullControl(owner, true)));
        };
    }

    /**
     * Returns the creation attribute for a new private file: {@code rw-------}, or an access list with full control for {@code owner}.
     *
     * @param kind the file store's access-control mechanism
     * @param owner the owner of an access list (ignored for permission bits, and may then be {@code null})
     * @return the {@link FileAttribute} to pass when creating the file
     */
    public static FileAttribute<?> fileAccess(Kind kind, @Nullable UserPrincipal owner) {
        return switch (kind) {
            case POSIX -> PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
            case ACL -> new AclAttribute(List.of(fullControl(owner, false)));
        };
    }

    private static AclEntry fullControl(@Nullable UserPrincipal principal, boolean inheritable) {
        UserPrincipal owner = Objects.requireNonNull(principal, "owner");
        AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class));
        if (inheritable) {
            entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
        }
        return entry.build();
    }

    /**
     * Refuses the folder unless it is private, after setting it back to private where this user can.
     *
     * @param folder the folder to verify
     * @param probeFilePrefix the start of the name of the probe file that is made in the folder (or a writable ancestor on the same file store) to learn the user
     * @throws NullPointerException when {@code folder} or {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     * @throws RefusedException when the folder must not be used
     * @throws java.nio.file.NoSuchFileException when the path is not there
     * @throws IOException when reading or updating attributes fails
     */
    public static void requireFolder(Path folder, String probeFilePrefix) throws IOException {
        Objects.requireNonNull(folder, "folder");
        validateProbePrefix(probeFilePrefix);
        require(folder, true, null, probeFilePrefix);
    }

    /**
     * Refuses the folder unless it is private to {@code expectedOwner}, without creating any probe file.
     *
     * @param folder the folder to verify
     * @param expectedOwner the owner principal expected for the folder
     * @throws NullPointerException when {@code folder} or {@code expectedOwner} is {@code null}
     * @throws RefusedException when the folder must not be used
     * @throws java.nio.file.NoSuchFileException when the path is not there
     * @throws IOException when reading or updating attributes fails
     */
    public static void requireFolder(Path folder, UserPrincipal expectedOwner) throws IOException {
        Objects.requireNonNull(folder, "folder");
        Objects.requireNonNull(expectedOwner, "expectedOwner");
        require(folder, true, expectedOwner, null);
    }

    /**
     * {@link #requireFolder(Path, String)} for a file; the probe file is made beside it (or in a writable ancestor on the same file store).
     *
     * @param file the file to verify
     * @param probeFilePrefix the start of the name of the probe file that is made beside the file to learn the user
     * @throws NullPointerException when {@code file} or {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     * @throws RefusedException when the file must not be used
     * @throws java.nio.file.NoSuchFileException when the path is not there
     * @throws IOException when reading or updating attributes fails
     */
    public static void requireFile(Path file, String probeFilePrefix) throws IOException {
        Objects.requireNonNull(file, "file");
        validateProbePrefix(probeFilePrefix);
        require(file, false, null, probeFilePrefix);
    }

    /**
     * {@link #requireFolder(Path, UserPrincipal)} for a file, without creating any probe file.
     *
     * @param file the file to verify
     * @param expectedOwner the owner principal expected for the file
     * @throws NullPointerException when {@code file} or {@code expectedOwner} is {@code null}
     * @throws RefusedException when the file must not be used
     * @throws java.nio.file.NoSuchFileException when the path is not there
     * @throws IOException when reading or updating attributes fails
     */
    public static void requireFile(Path file, UserPrincipal expectedOwner) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(expectedOwner, "expectedOwner");
        require(file, false, expectedOwner, null);
    }

    private static void require(Path path, boolean folder, @Nullable UserPrincipal expectedOwner, @Nullable String probeFilePrefix) throws IOException {
        Optional<Problem> found = violation(path, folder, expectedOwner, probeFilePrefix);
        IOException notSet = null;
        if (found.equals(Optional.of(Problem.OTHER_ACCESS))) {
            try {
                restrict(path, folder, expectedOwner, probeFilePrefix);
            } catch (IOException failed) {
                notSet = failed;
            }
            found = violation(path, folder, expectedOwner, probeFilePrefix);
        }
        if (found.isPresent()) {
            throw new RefusedException(found.get(), path, notSet);
        }
    }

    /** What is wrong with the path now, or nothing; it changes nothing on the path (it makes and removes one probe file when learning the user). */
    static Optional<Problem> violation(Path path, boolean folder, String probeFilePrefix) throws IOException {
        validateProbePrefix(probeFilePrefix);
        return violation(path, folder, null, probeFilePrefix);
    }

    private static Optional<Problem> violation(Path path, boolean folder, @Nullable UserPrincipal expectedOwner, @Nullable String probeFilePrefix) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || attributes.isOther()) {
            return Optional.of(Problem.LINK);
        }
        if (folder ? !attributes.isDirectory() : !attributes.isRegularFile()) {
            return Optional.of(Problem.WRONG_KIND);
        }
        UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
        if (Files.getFileStore(path).supportsFileAttributeView(POSIX_VIEW)) {
            if (isAnotherOwner(owner, path, folder, expectedOwner, probeFilePrefix)) {
                return Optional.of(Problem.NOT_OWNER);
            }
            Set<PosixFilePermission> bits = posix(path).readAttributes().permissions();
            return bits.stream().anyMatch(bit -> !ownerBits().contains(bit)) ? Optional.of(Problem.OTHER_ACCESS) : Optional.empty();
        }
        if (!Files.getFileStore(path).supportsFileAttributeView(ACL_VIEW)) {
            return Optional.of(Problem.UNSUPPORTED);
        }
        if (isAnotherOwner(owner, path, folder, expectedOwner, probeFilePrefix)) {
            return Optional.of(Problem.NOT_OWNER);
        }
        List<AclEntry> allowed = acl(path).getAcl().stream().filter(entry -> entry.type() == AclEntryType.ALLOW).toList();
        boolean userAlone = !allowed.isEmpty() && allowed.stream().allMatch(entry -> entry.principal().equals(owner));
        return userAlone ? Optional.empty() : Optional.of(Problem.OTHER_ACCESS);
    }

    /** Only for a path this user owns: another account's path is not changed, and reading it again refuses it. */
    private static void restrict(Path path, boolean folder, @Nullable UserPrincipal expectedOwner, @Nullable String probeFilePrefix) throws IOException {
        UserPrincipal owner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
        if (isAnotherOwner(owner, path, folder, expectedOwner, probeFilePrefix)) {
            return;
        }
        if (Files.getFileStore(path).supportsFileAttributeView(POSIX_VIEW)) {
            PosixFileAttributeView view = posix(path);
            Set<PosixFilePermission> bits = EnumSet.copyOf(ownerBits());
            bits.retainAll(view.readAttributes().permissions());
            view.setPermissions(bits);
            return;
        }
        acl(path).setAcl(List.of(fullControl(owner, folder)));
    }

    private static Set<PosixFilePermission> ownerBits() {
        return EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE);
    }

    /** Whether {@code owner} is not {@code expectedOwner}, or (when {@code expectedOwner} is {@code null}) not the owner assigned to a probe file on the same file store. */
    private static boolean isAnotherOwner(UserPrincipal owner, Path path, boolean folder, @Nullable UserPrincipal expectedOwner, @Nullable String probeFilePrefix) throws IOException {
        if (expectedOwner != null) {
            return !owner.equals(expectedOwner);
        }
        String prefix = validateProbePrefix(Objects.requireNonNull(probeFilePrefix, "probeFilePrefix"));
        Path candidateDir = folder ? path.toAbsolutePath().normalize() : path.toAbsolutePath().normalize().getParent();
        if (candidateDir == null) {
            return true;
        }
        FileStore targetStore = Files.getFileStore(candidateDir);
        for (Path dir = candidateDir; dir != null; dir = dir.getParent()) {
            try {
                Path probeDir = dir.toRealPath();
                if (!Files.getFileStore(probeDir).equals(targetStore)) {
                    return true;
                }
                FileTime before = readModifiedTime(probeDir);
                Path probe = Files.createTempFile(probeDir, prefix, ".tmp");
                return !owner.equals(readProbeOwnerAndClean(probe, probeDir, before));
            } catch (AccessDeniedException noRight) {
                LOG.log(System.Logger.Level.DEBUG, "No file can be made in directory to learn the user; trying parent ({0})", noRight.getClass().getSimpleName());
            }
        }
        // No writable ancestor on the same file store: fail closed as not owned by this user.
        return true;
    }

    private static UserPrincipal readProbeOwnerAndClean(Path probe, Path dir, @Nullable FileTime before) throws IOException {
        Throwable primary = null;
        try {
            return Files.getOwner(probe, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException | Error failed) {
            primary = failed;
            throw failed;
        } finally {
            try {
                Files.deleteIfExists(probe);
            } catch (IOException | RuntimeException | Error cleanupFailed) {
                if (primary != null) {
                    primary.addSuppressed(cleanupFailed);
                } else {
                    throw cleanupFailed;
                }
            } finally {
                restoreModifiedTime(dir, before);
            }
        }
    }

    private static @Nullable FileTime readModifiedTime(Path probeDir) {
        try {
            return Files.getLastModifiedTime(probeDir);
        } catch (IOException | SecurityException unreadable) {
            LOG.log(System.Logger.Level.DEBUG, "Could not read directory modification time before owner probe ({0})", unreadable.getClass().getSimpleName());
            return null;
        }
    }

    private static void restoreModifiedTime(Path probeDir, @Nullable FileTime before) {
        if (before == null) {
            return;
        }
        try {
            java.nio.file.attribute.BasicFileAttributeView view = Files.getFileAttributeView(probeDir, java.nio.file.attribute.BasicFileAttributeView.class);
            if (view != null) {
                view.setTimes(before, null, null);
            }
        } catch (IOException | SecurityException notRestored) {
            LOG.log(System.Logger.Level.DEBUG, "Could not restore directory modification time after owner probe ({0})", notRestored.getClass().getSimpleName());
        }
    }

    private static PosixFileAttributeView posix(Path path) {
        return Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    private static AclFileAttributeView acl(Path path) {
        return Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }
}
