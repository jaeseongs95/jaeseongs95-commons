// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * What a folder above a folder of secrets must be: one that no other ordinary account can change. Such a folder need not be
 * private (a home is often owned by the system and carries inherited entries), but an account that may add to it, delete from
 * it, rename in it or re-permission it could put a folder of its own where the private one is. The kind of the volume
 * ({@link FileKind}) decides what is asked: with permission bits only the owner, which must be the current account; with ACLs
 * the owner, which may also be an administrative account, and that no ALLOW entry of another ordinary account holds one of
 * {@link #CONTROL}. DENY entries and entries that apply only to what is inherited below grant nothing on the folder itself.
 * Only the folder itself is looked at, and nothing is changed.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TrustedAncestor {

    /** The rights that let an account put another entry in the place of one in a folder, or change who may do so. */
    public static final Set<AclEntryPermission> CONTROL = Collections.unmodifiableSet(EnumSet.of(
            AclEntryPermission.WRITE_DATA, AclEntryPermission.APPEND_DATA, AclEntryPermission.DELETE,
            AclEntryPermission.DELETE_CHILD, AclEntryPermission.WRITE_ACL, AclEntryPermission.WRITE_OWNER));

    /**
     * Refuses {@code folder} unless no other ordinary account can change it.
     *
     * @param folder         the folder
     * @param current        the account of the caller
     * @param administrative whether an account is one that can already do anything to the caller's files; asked only where the
     *                       volume has ACLs
     * @throws PathGuards.LinkException  when {@code folder} is a link or a reparse point
     * @throws ExposedPathException      when another account owns the folder or may change it, or the volume has neither
     *                                   permission bits nor ACLs
     * @throws IOException               when the folder is no folder or its access cannot be read
     */
    public static void require(Path folder, UserPrincipal current, Predicate<UserPrincipal> administrative) throws IOException {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(administrative, "administrative");
        PathGuards.requirePlainDirectory(folder);
        FileKind kind = FileKind.of(folder)
                .orElseThrow(() -> new ExposedPathException(folder, List.of(new Exposure.Unprotectable())));
        Predicate<UserPrincipal> trusted = kind == FileKind.ACL ? administrative.or(current::equals) : current::equals;
        List<Exposure> found = new ArrayList<>();
        UserPrincipal owner = kind == FileKind.ACL ? AclAccess.owner(folder)
                : Files.readAttributes(folder, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS).owner();
        if (!trusted.test(owner)) {
            found.add(new Exposure.NotOwner(owner.getName()));
        }
        if (kind == FileKind.ACL) {
            for (AclEntry entry : AclAccess.read(folder)) {
                if (entry.type() != AclEntryType.ALLOW || entry.flags().contains(AclEntryFlag.INHERIT_ONLY)
                        || Collections.disjoint(entry.permissions(), CONTROL) || trusted.test(entry.principal())) {
                    continue;
                }
                Set<AclEntryPermission> control = EnumSet.copyOf(CONTROL);
                control.retainAll(entry.permissions());
                found.add(new Exposure.Principal(entry.principal().getName(), control));
            }
        }
        if (!found.isEmpty()) {
            throw new ExposedPathException(folder, found);
        }
    }
}
