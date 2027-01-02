// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.files.PosixAccess;
import io.github.jaeseongs95.commons.process.ProcessAccount;

/**
 * Who may use a file that {@link PinnedDirectory#writeAtomic(String, NewFile, PinnedDirectory.Content)} makes, and what it may
 * take the place of. All of it is settled on the file before it has its name.
 *
 * @param permissions the mode the file is created with, where the file system has POSIX permissions
 * @param exact       whether it is given the mode once more, because the umask or a change of its owner may have taken some of it
 * @param owner       the owner it is given, or {@code null} for the account of the process; only for POSIX permissions
 * @param group       the group it is given, or {@code null} for the one it is created with; only for POSIX permissions
 * @param protection  what makes it private before its first byte is written ({@link PathProtection#creation} and
 *                    {@link PathProtection#settleNew}), or {@code null} when the mode alone does, or the ACL it inherits
 * @param existing    what it may take the place of
 */
public record NewFile(String permissions, boolean exact, @Nullable UserPrincipal owner, @Nullable GroupPrincipal group,
        @Nullable PathProtection protection, AtomicFiles.Existing existing) {

    /**
     * Checks the parts that every file needs.
     *
     * @throws NullPointerException when {@code permissions} or {@code existing} is {@code null}
     */
    public NewFile {
        Objects.requireNonNull(permissions, "permissions");
        Objects.requireNonNull(existing, "existing");
    }

    /**
     * A file with {@code mode} that replaces a plain file.
     *
     * @param mode who may read the file
     * @return the file
     */
    public static NewFile of(PinnedDirectory.NewFileMode mode) {
        return new NewFile(mode.permissions(), mode.exact(), null, null, null, AtomicFiles.Existing.PLAIN_FILE);
    }

    /**
     * A file with the owner, the group and the mode of {@code state}, that replaces a plain file.
     *
     * @param state the access to give
     * @return the file
     */
    public static NewFile like(PosixAccess.State state) {
        return new NewFile(PosixFilePermissions.toString(state.mode()), true, state.owner(), state.group(), null,
                AtomicFiles.Existing.PLAIN_FILE);
    }

    /**
     * A file in {@code directory} that only the account of this process can use, as {@link PrivateTemp#file} makes one: its mode
     * says so where the file system has POSIX permissions, and an ACL with that account alone where it has ACLs.
     *
     * @param directory the folder the file is written in
     * @return the file
     * @throws IOException when the kind of the volume or the account of the process cannot be found
     */
    public static NewFile ownerOnly(Path directory) throws IOException {
        return ownerOnly(directory, Set.of());
    }

    /**
     * As {@link #ownerOnly(Path)}, and where the file system has ACLs the accounts of {@code readers} read the file too.
     *
     * @param directory the folder the file is written in
     * @param readers   the accounts that may read the file, asked for only by the caller; ignored without ACLs
     * @return the file
     * @throws IOException when the kind of the volume or the account of the process cannot be found
     */
    public static NewFile ownerOnly(Path directory, Set<UserPrincipal> readers) throws IOException {
        NewFile file = of(PinnedDirectory.NewFileMode.PRIVATE);
        if (FileKind.of(directory).orElse(null) != FileKind.ACL) {
            return file;
        }
        FileSystem fileSystem = directory.getFileSystem();
        AccessPolicy policy = new AccessPolicy(Set.of(ProcessAccount.principal(fileSystem)), readers, Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        return file.protectedBy(new FileProtection.Restricted(policy, OwnerOnly.AdministratorEntries.REPLACE_WITH_POLICY));
    }

    /**
     * This file for another owner and group.
     *
     * @param newOwner the owner, or {@code null} to leave the one it is created with
     * @param newGroup the group, or {@code null} to leave the one it is created with
     * @return the file
     */
    public NewFile ownedBy(@Nullable UserPrincipal newOwner, @Nullable GroupPrincipal newGroup) {
        return new NewFile(permissions, true, newOwner, newGroup, protection, existing);
    }

    /**
     * This file with another protection.
     *
     * @param newProtection what makes the file private
     * @return the file
     */
    public NewFile protectedBy(PathProtection newProtection) {
        return new NewFile(permissions, exact, owner, group, newProtection, existing);
    }

    /**
     * This file in the place of what {@code replaced} allows.
     *
     * @param replaced what may be replaced
     * @return the file
     */
    public NewFile over(AtomicFiles.Existing replaced) {
        return new NewFile(permissions, exact, owner, group, protection, replaced);
    }
}
