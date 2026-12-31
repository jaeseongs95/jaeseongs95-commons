// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;

/**
 * The one place a test takes the right to read a file or to list a folder away from its owner, by the means the file store has: an access list entry that denies it where the
 * store keeps access lists (Windows), the read bits of the permissions where it keeps those (Linux, macOS). The JDK says which view the store has; no operating system is named.
 *
 * <p>Whether the denial holds is then asked of the file system itself: an account the denial does not stop (the superuser, an administrator with the backup right) reads on, and
 * the test ends with an assumption that says so instead of failing or passing without the case. The right is given back when the returned denial is closed.
 */
public final class AccessDenials {
    private AccessDenials() {
    }

    /** A right taken away; closing it gives the right back. */
    public interface Denial extends AutoCloseable {
        @Override
        void close() throws IOException;
    }

    /**
     * Takes the right to read {@code file} from its owner; ends the test (assumption) when the file can still be read.
     *
     * @param file the file whose read access is temporarily denied
     * @return a handle that restores the original permissions when closed
     * @throws IOException if permissions or access lists cannot be read or modified
     */
    public static Denial denyRead(Path file) throws IOException {
        return verifyDenied(deny(file, AclEntryPermission.READ_DATA), () -> Files.isReadable(file),
                "this account reads a file whose read right was taken away (the superuser or an administrator): " + file);
    }

    /**
     * Takes the right to list {@code folder} from its owner (its entries can still be reached by name); ends the test (assumption) when it can still be listed.
     *
     * @param folder the directory whose listing access is temporarily denied
     * @return a handle that restores the original permissions when closed
     * @throws IOException if permissions or access lists cannot be read or modified
     */
    public static Denial denyListing(Path folder) throws IOException {
        return verifyDenied(deny(folder, AclEntryPermission.LIST_DIRECTORY), () -> listable(folder),
                "this account lists a folder whose listing right was taken away (the superuser or an administrator): " + folder);
    }

    @FunctionalInterface
    interface AccessCheck {
        boolean stillAllowed() throws IOException;
    }

    static Denial verifyDenied(Denial denial, AccessCheck check, String abortMessage) throws IOException {
        try {
            if (check.stillAllowed()) {
                Assumptions.abort(abortMessage);
            }
            return denial;
        } catch (Throwable failure) {
            try {
                denial.close();
            } catch (Throwable cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Whether the folder's entries can be read (a link to a folder is followed).
     *
     * @param folder the directory to attempt listing
     * @return {@code true} if the directory can be listed, {@code false} if access is denied
     * @throws IOException if opening or reading the directory fails for a reason other than access denial
     */
    public static boolean listable(Path folder) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            entries.forEach(_ -> { });
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private static Denial deny(Path path, AclEntryPermission right) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView(AclFileAttributeView.class)) {
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
            List<AclEntry> original = acl.getAcl();
            List<AclEntry> restricted = new ArrayList<>(original);
            restricted.addFirst(AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(Files.getOwner(path)).setPermissions(right).build());
            acl.setAcl(restricted);
            return () -> acl.setAcl(original);
        }
        if (store.supportsFileAttributeView(PosixFileAttributeView.class)) {
            PosixFileAttributeView posix = Files.getFileAttributeView(path, PosixFileAttributeView.class);
            Set<PosixFilePermission> original = posix.readAttributes().permissions();
            Set<PosixFilePermission> restricted = EnumSet.noneOf(PosixFilePermission.class);
            restricted.addAll(original);
            // Reading a file's bytes and listing a folder's names are both the read bit.
            restricted.removeAll(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ));
            posix.setPermissions(restricted);
            return () -> posix.setPermissions(original);
        }
        Assumptions.abort("this file store keeps neither access lists nor permission bits, so no right can be taken away: " + path);
        throw new IllegalStateException("unreachable");
    }
}
