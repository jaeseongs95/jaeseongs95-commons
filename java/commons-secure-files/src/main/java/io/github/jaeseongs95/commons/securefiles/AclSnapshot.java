// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * What a run that changes ACLs saves before its first change ({@link #read}) and puts back when it fails ({@link #putBack}): the owner, the entries and whether the
 * folder took nothing from above. It is the path itself that is read and changed, never what a link points at.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AclSnapshot {

    /**
     * What a path had.
     *
     * @param path    the folder or file
     * @param owner   its owner
     * @param acl     its entries
     * @param keptOut whether it took nothing from the folders above; false for a file
     */
    public record Saved(Path path, UserPrincipal owner, List<AclEntry> acl, boolean keptOut) {

        /** Keeps its own copy of the entries. */
        public Saved {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(owner, "owner");
            acl = List.copyOf(acl);
        }
    }

    /**
     * Opens a path that is closed to this process. A program that runs under another account may close its folders to the administrators, and the JDK is refused there;
     * the caller takes the path over by other means (on Windows with {@code takeown.exe}).
     */
    @FunctionalInterface
    public interface Takeover {

        /**
         * Gives {@code path} to an account that this process acts as, so that it may read and write its ACL and set its owner.
         *
         * @param path the closed folder or file
         * @return the account that owns the path now
         * @throws IOException when it cannot be taken
         */
        UserPrincipal take(Path path) throws IOException;
    }

    /** The calls of the file system that a closed path refuses; a test puts one in that refuses. */
    interface Calls {

        /** The calls of {@link AclAccess}. */
        Calls HOST = new Calls() {
        };

        default List<AclEntry> acl(Path path) throws IOException {
            return AclAccess.read(path);
        }

        default boolean keptOut(Path path) throws IOException {
            return AclAccess.keepsOutInherited(path);
        }

        default UserPrincipal owner(Path path) throws IOException {
            return AclAccess.owner(path);
        }

        default void write(Path path, List<AclEntry> acl, boolean keptOut) throws IOException {
            AclAccess.set(path, acl, keptOut);
        }

        default void giveTo(Path path, UserPrincipal owner) throws IOException {
            AclAccess.setOwner(path, owner);
        }
    }

    /**
     * What the path has now; nothing is changed.
     *
     * @param path the folder or file
     * @return what to put back
     * @throws AccessDeniedException when the path is closed to this account
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or reading fails
     */
    public static Saved read(Path path) throws IOException {
        return new Saved(path, AclAccess.owner(path), AclAccess.read(path), AclAccess.keepsOutInherited(path));
    }

    /**
     * Puts every saved path back, the last saved first (a file before its folder). A path that is as it was is not touched, and one that is gone is passed over. A path
     * that is closed to this process is opened by {@code takeover}; the ACL it had closes it again. A path that cannot be put back does not stop the others.
     *
     * @param saved    what {@link #read} gave, in the order it was saved
     * @param takeover what opens a closed path
     * @throws IOException when a path could not be put back; its message names each failure, which is also attached as a suppressed exception
     */
    public static void putBack(List<Saved> saved, Takeover takeover) throws IOException {
        putBack(saved, takeover, Calls.HOST);
    }

    static void putBack(List<Saved> saved, Takeover takeover, Calls calls) throws IOException {
        Objects.requireNonNull(takeover, "takeover");
        List<IOException> failures = new ArrayList<>();
        for (Saved before : saved.reversed()) {
            try {
                // a path that cannot be looked at is a failure, not a path that is gone
                if (PathGuards.attributesIfPresent(before.path(), LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                    continue;
                }
                try {
                    putBackEntries(before, calls);
                } catch (AccessDeniedException closed) {
                    takeover.take(before.path());
                    putBackEntries(before, calls);
                }
                putBackOwner(before, takeover, calls);
            } catch (IOException notRestored) {
                failures.add(notRestored);
            }
        }
        if (failures.isEmpty()) {
            return;
        }
        IOException all = new IOException("the saved access could not be put back everywhere: " + failures.stream()
                .map(failure -> failure.getClass().getSimpleName() + ": " + failure.getMessage()).collect(Collectors.joining("; ")));
        failures.forEach(all::addSuppressed);
        throw all;
    }

    private static void putBackEntries(Saved before, Calls calls) throws IOException {
        if (!calls.acl(before.path()).equals(before.acl()) || calls.keptOut(before.path()) != before.keptOut()) {
            calls.write(before.path(), before.acl(), before.keptOut());
        }
    }

    private static void putBackOwner(Saved before, Takeover takeover, Calls calls) throws IOException {
        try {
            if (calls.owner(before.path()).equals(before.owner())) {
                return;
            }
        } catch (AccessDeniedException closed) {
            // the restored ACL may give this process nothing, not even the right to read the owner
            System.getLogger(AclSnapshot.class.getName()).log(System.Logger.Level.DEBUG, "The owner cannot be read; it is set ({0})",
                    closed.getClass().getSimpleName());
        }
        try {
            calls.giveTo(before.path(), before.owner());
        } catch (AccessDeniedException closed) {
            giveOnceTaken(before, takeover, calls);
        }
    }

    /** Sets the owner of a path that refused it: the process takes it, lets itself in for the moment and leaves the ACL as it was put back. */
    private static void giveOnceTaken(Saved before, Takeover takeover, Calls calls) throws IOException {
        Path path = before.path();
        UserPrincipal taker = takeover.take(path);
        if (taker.equals(before.owner())) {
            return;
        }
        List<AclEntry> open = new ArrayList<>(before.acl());
        open.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(taker)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build());
        calls.write(path, open, before.keptOut());
        try {
            calls.giveTo(path, before.owner());
        } finally {
            calls.write(path, before.acl(), before.keptOut());
        }
    }
}
