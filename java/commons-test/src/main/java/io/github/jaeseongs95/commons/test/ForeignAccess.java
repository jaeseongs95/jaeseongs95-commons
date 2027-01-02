// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

/**
 * Opens a file or folder of the test's own to accounts that are not the user, with no administrator right, and says who can reach one. Where the file store keeps access lists, the
 * account is the well-known group of everyone, asked of the system by its security identifier (its name is spelled by the system's language); where it keeps permission bits, the group
 * and the others get the bits.
 */
public final class ForeignAccess {
    /** The security identifier of the group of everyone. */
    private static final String EVERYONE = "S-1-1-0";
    private static final long LOOKUP_SECONDS = 60;
    private static final Set<AclEntryPermission> READ = Set.of(AclEntryPermission.READ_DATA, AclEntryPermission.READ_NAMED_ATTRS, AclEntryPermission.READ_ATTRIBUTES,
            AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE);
    private static final AtomicReference<@Nullable String> EVERYONE_NAME = new AtomicReference<>();

    private ForeignAccess() {
    }

    /**
     * Lets other accounts read and write (and for a folder enter) {@code path}.
     *
     * @param path the file or directory to open to other accounts
     * @throws IOException if file permissions or access lists cannot be read or updated, or the group of everyone cannot be looked up
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static void grant(Path path) throws IOException {
        FileStore store = Files.getFileStore(path);
        boolean directory = Files.isDirectory(path);
        if (store.supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> bits = new HashSet<>(Files.getPosixFilePermissions(path));
            bits.addAll(PosixFilePermissions.fromString(directory ? "rwxrwxrwx" : "rw-rw-rw-"));
            Files.setPosixFilePermissions(path, bits);
            return;
        }
        AclFileAttributeView view = aclView(store, path);
        UserPrincipal everyone = path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(everyoneName());
        Set<AclEntryFlag> flags = directory ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT) : EnumSet.noneOf(AclEntryFlag.class);
        Set<AclEntryPermission> rights = EnumSet.copyOf(READ);
        rights.add(AclEntryPermission.WRITE_DATA);
        rights.add(AclEntryPermission.EXECUTE);
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(everyone).setPermissions(rights).setFlags(flags).build());
        view.setAcl(entries);
    }

    /**
     * Returns whether anyone other than the owner of {@code path} has access to it.
     *
     * @param path the file or directory to inspect
     * @return {@code true} if another account or group has access
     * @throws IOException if file permissions or access lists cannot be read
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static boolean isOpenToOthers(Path path) throws IOException {
        return isOpenToOthers(path, List.of());
    }

    /**
     * {@link #isOpenToOthers(Path)} where the accounts of {@code allowed} do not count (on a file store with access lists; permission bits name no accounts).
     *
     * @param path the file or directory to inspect
     * @param allowed accounts besides the owner whose access is expected, such as the administrators
     * @return {@code true} if an account that is neither the owner nor allowed has access
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isOpenToOthers(Path path, Collection<UserPrincipal> allowed) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path).stream().anyMatch(bit -> !bit.name().startsWith("OWNER_"));
        }
        AclFileAttributeView view = aclView(store, path);
        UserPrincipal owner = view.getOwner();
        return view.getAcl().stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner) && !allowed.contains(entry.principal()));
    }

    /**
     * Whether {@code path} is the owner's alone: permission bits of the owner only, or an access list of one or more entries that all allow the owner.
     *
     * @param path the file or directory to inspect
     * @return {@code true} if only the owner has access
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isOwnerOnly(Path path) throws IOException {
        return isOwnerOnly(path, List.of());
    }

    /**
     * {@link #isOwnerOnly(Path)} where the accounts of {@code readers} may also read (and, for a folder, enter) it, and nothing more.
     *
     * @param path the file or directory to inspect, not followed when it is a link
     * @param readers accounts besides the owner that may read
     * @return {@code true} if the owner and the readers, the latter with read rights only, are the only ones with access
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isOwnerOnly(Path path, Collection<UserPrincipal> readers) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path).stream().allMatch(bit -> bit.name().startsWith("OWNER_"));
        }
        AclFileAttributeView view = aclView(store, path);
        UserPrincipal owner = view.getOwner();
        Set<AclEntryPermission> readable = EnumSet.copyOf(READ);
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            readable.add(AclEntryPermission.EXECUTE);
        }
        List<AclEntry> entries = view.getAcl();
        return !entries.isEmpty() && entries.stream().allMatch(entry -> entry.type() == AclEntryType.ALLOW
                && (entry.principal().equals(owner) || readers.contains(entry.principal()) && readable.containsAll(entry.permissions())));
    }

    private static AclFileAttributeView aclView(FileStore store, Path path) {
        if (!store.supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new UnsupportedOperationException("The file store supports neither POSIX permissions nor ACL views: " + path);
        }
        return Files.getFileAttributeView(path, AclFileAttributeView.class);
    }

    /** The name this system gives the group of everyone, asked once. */
    private static String everyoneName() throws IOException {
        String known = EVERYONE_NAME.get();
        if (known != null) {
            return known;
        }
        Path shell = HostShells.powerShell().orElseThrow(() -> new IOException("no PowerShell to ask the name of the group " + EVERYONE));
        Path output = Files.createTempFile("account-", ".out");
        try {
            Process process = new ProcessBuilder(shell.toString(), "-NoProfile", "-NonInteractive", "-Command",
                    "[Console]::OutputEncoding=[Text.Encoding]::UTF8; [Console]::Out.Write((New-Object Security.Principal.SecurityIdentifier '" + EVERYONE
                            + "').Translate([Security.Principal.NTAccount]).Value)").redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!process.waitFor(LOOKUP_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) {
                    throw new IOException("the name of the group " + EVERYONE + " was not told");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while asking the name of the group " + EVERYONE, interrupted);
            } finally {
                process.destroyForcibly();
            }
            // A byte order mark, if the console writes one, is no part of the name.
            String name = Files.readString(output, StandardCharsets.UTF_8).replace("\uFEFF", "").strip();
            if (name.isEmpty()) {
                throw new IOException("the name of the group " + EVERYONE + " is empty");
            }
            EVERYONE_NAME.set(name);
            return name;
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
