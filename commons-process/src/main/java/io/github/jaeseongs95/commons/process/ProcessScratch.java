// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.OwnerOnly;

/**
 * Scratch files in a folder of their own under a root that the caller names (the user's home, or a root the caller owns). The folder and its files are private to their owner from
 * their first instant ({@link OwnerOnly}) and each is checked to be so once it is made, so a scratch that cannot be made private is never used. Nothing above the folder is looked at:
 * the root and the folders over it belong to the user, and the whole PC is trusted (a home that its group may write, or one that is reached through
 * a link, is not refused).
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class ProcessScratch {
    private final Path directory;
    private final FileAttribute<?> fileAccess;
    private final OwnerOnly.Kind kind;
    private final @Nullable UserPrincipal owner;

    static ProcessScratch open(Path trustedRoot, String prefix) throws IOException {
        Path root = trustedRoot.toRealPath();
        if (!Files.isDirectory(root)) throw new IOException("Process scratch root is not a directory: " + root);
        OwnerOnly.Kind kind = OwnerOnly.kindOf(root).orElseThrow(() -> new IOException("Process scratch permissions cannot be set: " + root));
        UserPrincipal owner = kind == OwnerOnly.Kind.ACL ? OwnerOnly.ownerOfNewFiles(root.resolve(prefix), prefix + "-owner-") : null;
        FileAttribute<?> folderAccess = OwnerOnly.folderAccess(kind, owner);
        FileAttribute<?> fileAccess = OwnerOnly.fileAccess(kind, owner);
        try {
            Path directory = Files.createTempDirectory(root, prefix + "-", folderAccess);
            var scratch = new ProcessScratch(directory, fileAccess, kind, owner);
            try {
                scratch.requirePrivate(directory);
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
                requirePrivate(file);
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

    /** What was made is private to its owner: no permission bit for the group or others, or an access list that grants the owner its use. */
    private void requirePrivate(Path path) throws IOException {
        if (kind == OwnerOnly.Kind.POSIX) {
            for (PosixFilePermission permission : Files.getPosixFilePermissions(path)) {
                if (permission.name().startsWith("GROUP_") || permission.name().startsWith("OTHERS_")) {
                    throw new IOException("Scratch is accessible by another user: " + path);
                }
            }
            return;
        }
        var view = Files.getFileAttributeView(path, AclFileAttributeView.class);
        if (view == null) throw new IOException("Cannot verify scratch ACL: " + path);
        boolean ownerAllowed = view.getAcl().stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW
                && entry.principal().equals(owner) && !entry.flags().contains(AclEntryFlag.INHERIT_ONLY)
                && entry.permissions().containsAll(EnumSet.of(AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA,
                        AclEntryPermission.READ_ACL, AclEntryPermission.WRITE_ACL, AclEntryPermission.DELETE)));
        if (!ownerAllowed) throw new IOException("Scratch ACL does not grant its owner access: " + path);
    }
}
