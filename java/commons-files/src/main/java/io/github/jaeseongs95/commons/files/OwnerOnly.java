// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileStore;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The {@link PathProtection} that the JDK alone gives: a path that only its owner and the accounts its {@link AccessPolicy} names may use. It decides by what the file store of the path
 * offers and not by the name of the operating system: permission bits ({@code posix} view, {@code rwx------} for a folder and {@code rw-------} for a file) or an access list
 * ({@code acl} view). Both are the attribute that a create call takes, so the folder or file is private from its first instant and nothing is narrowed afterward. A volume with neither
 * cannot be protected and is refused.
 *
 * <p>The JDK writes an access list without stopping the entries of the folder above from coming back ({@link PathProtection.Settlement#inheritanceBlocked()} is {@code false}). An
 * implementation that can stop it gives its own {@link AclWriter} and reuses everything else.
 *
 * <p>The owner of a new file, where the policy cannot name it, is learnt by {@link #ownerOfNewFiles}, the only call that makes a file.
 */
public final class OwnerOnly implements PathProtection {

    /** Writes the access list of a path. */
    @FunctionalInterface
    public interface AclWriter {
        /**
         * Puts {@code entries} in the place of the access list of {@code path}, which is no link.
         *
         * @param path the folder or file
         * @param entries the new list
         * @throws IOException when the list cannot be written
         */
        void write(Path path, List<AclEntry> entries) throws IOException;

        /**
         * Whether {@link #write} also keeps the entries of the folders above out of the path.
         *
         * @return {@code true} when nothing is inherited after a write
         */
        default boolean blocksInheritance() {
            return false;
        }
    }

    /** The probe could not be made because no folder of the path exists, so the owner of a new file cannot be learnt. */
    public static final class OwnerUnknownException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        OwnerUnknownException(Path path) {
            super("No folder of the path exists to learn the owner of a new file from: " + path);
        }
    }

    /** The access list as the attribute that a create call takes. */
    private record AclAttribute(List<AclEntry> value) implements FileAttribute<List<AclEntry>> {
        @Override
        public String name() {
            return "acl:acl";
        }
    }

    private final AccessPolicy policy;
    private final AclWriter writer;

    /**
     * The protection of {@code policy}, writing access lists as the JDK does.
     *
     * @param policy who may use the paths
     */
    public OwnerOnly(AccessPolicy policy) {
        this(policy, OwnerOnly::setAcl);
    }

    /**
     * The protection of {@code policy}, writing access lists with {@code writer}.
     *
     * @param policy who may use the paths
     * @param writer how an access list is written
     */
    public OwnerOnly(AccessPolicy policy, AclWriter writer) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    private static void setAcl(Path path, List<AclEntry> entries) throws IOException {
        aclView(path).setAcl(entries);
    }

    @Override
    public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
        return switch (kind(path)) {
            case POSIX -> new FileAttribute<?>[] {
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(directory ? FileModes.PRIVATE_DIRECTORY : FileModes.PRIVATE))};
            case ACL -> new FileAttribute<?>[] {new AclAttribute(policy.entries(directory))};
        };
    }

    private static FileKind kind(Path path) throws IOException {
        return FileKind.of(path).orElseThrow(() -> new ExposedPathException(path, List.of(new Exposure.Unprotectable())));
    }

    @Override
    public List<Exposure> inspect(Path path) throws IOException {
        BasicFileAttributes attributes = PathGuards.requireNotLink(path);
        var kind = FileKind.of(path);
        if (kind.isEmpty()) {
            return List.of(new Exposure.Unprotectable());
        }
        if (kind.get() == FileKind.POSIX) {
            PosixFileAttributes posix = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return policy.judge(posix.owner(), posix.permissions());
        }
        AclFileAttributeView view = aclView(path);
        return policy.judge(view.getOwner(), view.getAcl(), attributes.isDirectory());
    }

    @Override
    public Settlement repair(Path path) throws IOException {
        List<Exposure> found = inspect(path);
        if (found.stream().anyMatch(exposure -> exposure instanceof Exposure.NotOwner || exposure instanceof Exposure.Unprotectable)) {
            throw new ExposedPathException(path, found);
        }
        if (kind(path) == FileKind.POSIX) {
            if (!found.isEmpty()) {
                PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
                Set<PosixFilePermission> bits = AccessPolicy.ownerBits();
                bits.retainAll(view.readAttributes().permissions());
                view.setPermissions(bits);
                requireClosed(path);
            }
            return new Settlement(found, true);
        }
        if (found.isEmpty() && !writer.blocksInheritance()) {
            return new Settlement(found, false);
        }
        writeEntries(path);
        requireClosed(path);
        return new Settlement(found, writer.blocksInheritance());
    }

    @Override
    public Settlement settleNew(Path justMade) throws IOException {
        PathGuards.requireNotLink(justMade);
        if (kind(justMade) == FileKind.POSIX) {
            // Permission bits were given at creation; a change by path here could reach a file that took its place.
            requireClosed(justMade);
            return new Settlement(List.of(), true);
        }
        FileOwnerAttributeView owner = Files.getFileAttributeView(justMade, FileOwnerAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (owner != null && !policy.owners().isEmpty() && !policy.owners().contains(owner.getOwner())) {
            owner.setOwner(policy.owners().iterator().next());
        }
        List<Exposure> found = inspect(justMade);
        if (!found.isEmpty() || writer.blocksInheritance()) {
            writeEntries(justMade);
            requireClosed(justMade);
        }
        return new Settlement(found, writer.blocksInheritance());
    }

    /** The list of the policy, followed by the entries that the administrators already had. */
    private void writeEntries(Path path) throws IOException {
        boolean directory = PathGuards.requireNotLink(path).isDirectory();
        List<AclEntry> entries = new ArrayList<>(policy.entries(directory));
        for (AclEntry entry : aclView(path).getAcl()) {
            if (policy.administrators().contains(entry.principal()) && !policy.owners().contains(entry.principal())
                    && !policy.readers().contains(entry.principal())) {
                entries.add(entry);
            }
        }
        writer.write(path, List.copyOf(entries));
    }

    private void requireClosed(Path path) throws IOException {
        List<Exposure> left = inspect(path);
        if (!left.isEmpty()) {
            throw new ExposedPathException(path, left);
        }
    }

    private static AclFileAttributeView aclView(Path path) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new FileSystemException(path.toString(), null, "the access list cannot be read: the file system has no ACLs");
        }
        return view;
    }

    /**
     * Returns the principal the file system gives as the owner of a file this process creates in the nearest folder of {@code path} that exists (which is the folder the caller is about to
     * create in): an empty probe file is made there, its owner read and the probe deleted, and the folder is given back the time of its last change. Where this process may not create a
     * file in that folder, a folder above it on the same file store is asked. No account is looked up by name. For a relative path the folders above it include the current folder and
     * those above that, so the probe may be made, and deleted again, in the current folder.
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
        ProbeFiles.validatePrefix(probeFilePrefix);
        Path folder = path.toAbsolutePath().normalize().getParent();
        while (folder != null && !Files.isDirectory(folder)) {
            folder = folder.getParent();
        }
        if (folder == null) {
            throw new OwnerUnknownException(path);
        }
        AccessDeniedException denied = null;
        @Nullable FileStore store = null;
        for (Path candidate = folder; candidate != null; candidate = candidate.getParent()) {
            if (store != null && !store.equals(Files.getFileStore(candidate))) {
                break;
            }
            FileTime before = ProbeFiles.modifiedTime(candidate);
            try {
                Path probe = Files.createTempFile(candidate, probeFilePrefix, ".tmp");
                return readOwnerAndClean(probe, candidate, before);
            } catch (AccessDeniedException noRight) {
                System.getLogger(OwnerOnly.class.getName()).log(System.Logger.Level.DEBUG,
                        "No file can be made in a folder to learn the user; the one above is asked ({0})", noRight.getClass().getSimpleName());
                denied = noRight;
                store = Files.getFileStore(folder);
            }
        }
        throw Objects.requireNonNull(denied, "denied");
    }

    private static UserPrincipal readOwnerAndClean(Path probe, Path dir, @Nullable FileTime before) throws IOException {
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
                ProbeFiles.restoreModifiedTime(dir, before);
            }
        }
    }
}
