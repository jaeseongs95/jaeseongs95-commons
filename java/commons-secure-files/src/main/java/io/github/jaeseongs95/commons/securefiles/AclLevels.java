// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.AccessPolicy;

/**
 * The entries of an access list that give an account one level of right in a folder and what is below it, from the narrowest to the widest. A value: nothing of a file system
 * is read or written here ({@link AclAccess} does that).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AclLevels {

    /** A right in a folder; a later constant is wider than an earlier one. */
    public enum Level {
        /** The folder itself can be listed and passed through; nothing in it takes the right. */
        TRAVERSE,
        /** The folders can be listed and the files read, and no file inherits the right to run it. */
        READ,
        /** As {@link #READ}, with one entry that folders and files inherit: how secrets are protected. */
        SECRET,
        /** Read and run. */
        READ_EXECUTE,
        /** Everything but changing the access list and the owner. */
        MODIFY
    }

    private static final Set<AclEntryPermission> READ_EXECUTE = Collections.unmodifiableSet(EnumSet.of(AclEntryPermission.READ_DATA,
            AclEntryPermission.READ_NAMED_ATTRS, AclEntryPermission.EXECUTE, AclEntryPermission.READ_ATTRIBUTES, AclEntryPermission.READ_ACL,
            AclEntryPermission.SYNCHRONIZE));

    private static final Set<AclEntryPermission> MODIFY = Collections.unmodifiableSet(
            EnumSet.complementOf(EnumSet.of(AclEntryPermission.WRITE_ACL, AclEntryPermission.WRITE_OWNER)));

    /**
     * Returns the entries that give {@code account} a level for one path.
     *
     * @param account the account
     * @param level the level
     * @param directory whether the path is a folder
     * @param granted whether the path is the folder that the level is given for, not one below it
     * @return the entries, none for a path that takes nothing of the level
     */
    public static List<AclEntry> entries(UserPrincipal account, Level level, boolean directory, boolean granted) {
        Objects.requireNonNull(account, "account");
        return switch (Objects.requireNonNull(level, "level")) {
            case TRAVERSE -> directory && granted ? List.of(allow(account, AccessPolicy.READ_FOLDER, Set.of())) : List.of();
            case READ -> directory ? readOfAFolder(account) : List.of(allow(account, AccessPolicy.READ_FILE, Set.of()));
            case SECRET -> List.of(allow(account, directory ? AccessPolicy.READ_FOLDER : AccessPolicy.READ_FILE, everyChild(directory)));
            case READ_EXECUTE -> List.of(allow(account, READ_EXECUTE, everyChild(directory)));
            case MODIFY -> List.of(allow(account, MODIFY, everyChild(directory)));
        };
    }

    /**
     * Returns {@code acl} with the read of {@link Level#SECRET} for {@code principal}, where the list does not give it yet. Nothing that the list allows is changed or
     * taken away.
     *
     * @param acl the list of a path
     * @param principal the account that reads
     * @param directory whether the path is a folder
     * @return the list itself when it gives the read already, else a longer copy
     */
    public static List<AclEntry> withRead(List<AclEntry> acl, UserPrincipal principal, boolean directory) {
        AclEntry read = entries(principal, Level.SECRET, directory, true).getFirst();
        if (acl.stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW && Objects.equals(entry.principal(), principal)
                && entry.permissions().containsAll(read.permissions()) && entry.flags().containsAll(read.flags()))) {
            return acl;
        }
        List<AclEntry> more = new ArrayList<>(acl);
        more.add(read);
        return List.copyOf(more);
    }

    private static Set<AclEntryFlag> everyChild(boolean directory) {
        return directory ? Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT) : Set.of();
    }

    /** Folders and files inherit different rights: a file that inherited the right to run it would be more than a reader of a file may have. */
    private static List<AclEntry> readOfAFolder(UserPrincipal account) {
        return List.of(allow(account, AccessPolicy.READ_FOLDER, Set.of(AclEntryFlag.DIRECTORY_INHERIT)),
                allow(account, AccessPolicy.READ_FILE, Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.INHERIT_ONLY)));
    }

    private static AclEntry allow(UserPrincipal who, Set<AclEntryPermission> permissions, Set<AclEntryFlag> flags) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions).setFlags(flags).build();
    }
}
