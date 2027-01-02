// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;

/**
 * Scratch files in a folder of their own under a root that the caller names (the user's home, or a root the caller owns). The folder and its files are private to their owner from
 * their first instant ({@link OwnerOnly}) and each is checked to be so once it is made, so a scratch that cannot be made private is never used. Nothing above the folder is looked at:
 * the root and the folders over it belong to the user, and the whole PC is trusted (a home that its group may write, or one that is reached through
 * a link, is not refused).
 */
final class ProcessScratch {
    private static final EnumSet<AclEntryPermission> REQUIRED_OWNER_PERMISSIONS = EnumSet.of(
            AclEntryPermission.READ_DATA,
            AclEntryPermission.WRITE_DATA,
            AclEntryPermission.READ_ACL,
            AclEntryPermission.WRITE_ACL,
            AclEntryPermission.DELETE);

    private final Path directory;
    private final FileAttribute<?>[] fileAccess;
    private final FileKind kind;
    private final @Nullable UserPrincipal owner;

    private ProcessScratch(Path directory, FileAttribute<?>[] fileAccess, FileKind kind, @Nullable UserPrincipal owner) {
        this.directory = directory;
        this.fileAccess = fileAccess;
        this.kind = kind;
        this.owner = owner;
    }

    static ProcessScratch open(Path trustedRoot, String prefix) throws IOException {
        Objects.requireNonNull(trustedRoot, "trustedRoot");
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.isEmpty()
                || prefix.indexOf('/') >= 0
                || prefix.indexOf('\\') >= 0
                || prefix.indexOf(':') >= 0
                || prefix.indexOf('\0') >= 0
                || ".".equals(prefix)
                || prefix.contains("..")) {
            throw new IllegalArgumentException("Scratch prefix must be a non-empty file name prefix: " + prefix);
        }
        Path root = trustedRoot.toRealPath();
        if (!Files.isDirectory(root)) throw new IOException("Process scratch root is not a directory: " + root);
        FileKind kind = FileKind.of(root).orElseThrow(() -> new IOException("Process scratch permissions cannot be set: " + root));
        UserPrincipal owner = kind == FileKind.ACL ? OwnerOnly.ownerOfNewFiles(root.resolve(prefix), prefix + "-owner-") : null;
        OwnerOnly protection = new OwnerOnly(new AccessPolicy(owner == null ? Set.of() : Set.of(owner), Set.of(), Set.of()));
        FileAttribute<?>[] folderAccess = protection.creation(root, true);
        FileAttribute<?>[] fileAccess = protection.creation(root, false);
        try {
            Path directory = Files.createTempDirectory(root, prefix + "-", folderAccess);
            var scratch = new ProcessScratch(directory, fileAccess, kind, owner);
            try {
                scratch.requirePrivate(directory, true);
                return scratch;
            } catch (IOException failure) {
                try { Files.deleteIfExists(directory); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        } catch (UnsupportedOperationException unsupported) {
            throw new IOException("Process scratch permissions cannot be set atomically: " + root, unsupported);
        }
    }

    Path file(String suffix) throws IOException {
        try {
            Path file = Files.createTempFile(directory, "tool-", suffix, fileAccess);
            try {
                requirePrivate(file, false);
                return file;
            } catch (IOException failure) {
                try { Files.deleteIfExists(file); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        } catch (UnsupportedOperationException unsupported) {
            throw new IOException("Process scratch permissions cannot be set atomically: " + directory, unsupported);
        }
    }

    Path directory() { return directory; }

    /** What was made is a plain folder or file private to its owner: no permission bit for the group or others, or an access list that allows the owner alone. */
    private void requirePrivate(Path path, boolean directory) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink() || attrs.isOther() || (directory ? !attrs.isDirectory() : !attrs.isRegularFile())) {
            throw new IOException("Scratch is not a plain " + (directory ? "directory" : "file") + ": " + path);
        }
        if (kind == FileKind.POSIX) {
            for (PosixFilePermission permission : Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)) {
                if (permission.name().startsWith("GROUP_") || permission.name().startsWith("OTHERS_")) {
                    throw new IOException("Scratch is accessible by another user: " + path);
                }
            }
            return;
        }
        var view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IOException("Cannot verify scratch ACL: " + path);
        List<AclEntry> allowed = view.getAcl().stream().filter(entry -> entry.type() == AclEntryType.ALLOW).toList();
        if (allowed.stream().anyMatch(entry -> !entry.principal().equals(owner))) {
            throw new IOException("Scratch is accessible by another user: " + path);
        }
        boolean ownerAllowed = allowed.stream().anyMatch(entry -> !entry.flags().contains(AclEntryFlag.INHERIT_ONLY)
                && entry.permissions().containsAll(REQUIRED_OWNER_PERMISSIONS));
        if (!ownerAllowed) throw new IOException("Scratch ACL does not grant its owner access: " + path);
    }
}
