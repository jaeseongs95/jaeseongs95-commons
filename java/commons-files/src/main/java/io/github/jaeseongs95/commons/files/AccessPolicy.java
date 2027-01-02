// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Who may use a folder or a file, and the one judgment of whether a path keeps to it. The accounts are the caller's: this class looks none up and names none.
 *
 * <p>Whether the owner of a path is looked at is the caller's choice ({@link OwnerCheck}) and has no default. It is the same for both judgments.
 *
 * <p>An owner may do anything. A reader may read: the content of a file ({@link #READ_FILE}), the listing and traversal of a folder ({@link #READ_FOLDER}). An administrator is an
 * account that can take the ownership of any file, so no access list keeps it out: its entries are not judged, whatever rights they hold, and a path with an access list may
 * belong to it, as one that a program with its rights made does. Every other account may have no more
 * than the rights that show no content ({@link #HARMLESS}).
 *
 * <p>Permission bits name no account: there the owner must be one of {@code owners} (with {@link OwnerCheck#ONE_OF_OWNERS}), and no bit for the group or for others may be set, whatever readers the policy has. An access
 * list of the POSIX kind shows in the group bits, so it is refused with them.
 *
 * <p>With no owner no access list can be made, and with {@link OwnerCheck#ONE_OF_OWNERS} nothing is accepted (every path has an owner that is not among them).
 *
 * @param owners the accounts that may do anything, and one of which must own the path where the owner is checked
 * @param readers the accounts that may read and nothing more
 * @param administrators the accounts whose entries are not judged and that may own a path with an access list
 * @param ownerCheck whether the owner of a path is judged
 */
public record AccessPolicy(Set<UserPrincipal> owners, Set<UserPrincipal> readers, Set<UserPrincipal> administrators, OwnerCheck ownerCheck) {

    /** Whether the owner of a path is judged. */
    public enum OwnerCheck {
        /** The owner must be one of the owners of the policy; for a path with an access list it may also be one of the administrators. */
        ONE_OF_OWNERS,
        /** Whoever owns the path is accepted; only what its mode or access list allows is judged. An owner can open its path again at any time. */
        ANY
    }

    /** The rights that let another account look at metadata or wait on a handle without reading content: they expose nothing. */
    public static final Set<AclEntryPermission> HARMLESS = Collections.unmodifiableSet(
            EnumSet.of(AclEntryPermission.READ_ATTRIBUTES, AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE));
    /** The read of a file: data, attributes, access list and wait, without execute. */
    public static final Set<AclEntryPermission> READ_FILE = Collections.unmodifiableSet(EnumSet.of(AclEntryPermission.READ_DATA, AclEntryPermission.READ_NAMED_ATTRS,
            AclEntryPermission.READ_ATTRIBUTES, AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE));
    /** The read of a folder: listing and traversal. */
    public static final Set<AclEntryPermission> READ_FOLDER = Collections.unmodifiableSet(EnumSet.of(AclEntryPermission.READ_DATA, AclEntryPermission.READ_NAMED_ATTRS,
            AclEntryPermission.READ_ATTRIBUTES, AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE, AclEntryPermission.EXECUTE));

    /**
     * Copies the sets, keeping their order, which is the order of the entries of {@link #entries(boolean)}.
     *
     * @throws NullPointerException when a set, an account or the check is {@code null}
     */
    public AccessPolicy {
        owners = copy(owners);
        readers = copy(readers);
        administrators = copy(administrators);
        Objects.requireNonNull(ownerCheck, "ownerCheck");
    }

    /**
     * Returns the policy of a path that one account alone may use.
     *
     * @param owner the owner
     * @param ownerCheck whether the owner of a path is judged
     * @return a policy with that owner, no reader and no administrator
     */
    public static AccessPolicy ownedBy(UserPrincipal owner, OwnerCheck ownerCheck) {
        return new AccessPolicy(Set.of(owner), Set.of(), Set.of(), ownerCheck);
    }

    private static Set<UserPrincipal> copy(Set<UserPrincipal> accounts) {
        Set<UserPrincipal> copy = new LinkedHashSet<>(accounts);
        copy.forEach(Objects::requireNonNull);
        return Collections.unmodifiableSet(copy);
    }

    /**
     * Returns the access list that keeps to this policy: full control for each owner and the read for each reader that is no owner. The entries of a folder are inherited by the files and
     * folders made in it. Administrators get no entry.
     *
     * @param directory whether the list is for a folder
     * @return the entries, owners first
     * @throws IllegalStateException when the policy has no owner
     */
    public List<AclEntry> entries(boolean directory) {
        if (owners.isEmpty()) {
            throw new IllegalStateException("A policy without an owner makes no access list");
        }
        List<AclEntry> entries = new ArrayList<>();
        for (UserPrincipal owner : owners) {
            entries.add(allow(owner, EnumSet.allOf(AclEntryPermission.class), directory));
        }
        for (UserPrincipal reader : readers) {
            if (!owners.contains(reader)) {
                entries.add(allow(reader, directory ? READ_FOLDER : READ_FILE, directory));
            }
        }
        return List.copyOf(entries);
    }

    private static AclEntry allow(UserPrincipal principal, Set<AclEntryPermission> permissions, boolean directory) {
        AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(principal).setPermissions(permissions);
        if (directory) {
            entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
        }
        return entry.build();
    }

    /**
     * Judges an access list. A list without any ALLOW entry is an exposure: it grants nothing to the owner, and it is also what the JDK reports for a path with no list at all, which
     * everyone may use. Every ALLOW entry is judged, also one that a folder only hands down; DENY entries grant nothing.
     *
     * @param owner the owner of the path
     * @param acl the entries of the path
     * @param directory whether the path is a folder
     * @return everything that does not keep to the policy, a wrong owner (where the owner is checked) first; empty when the path keeps to it
     */
    public List<Exposure> judge(UserPrincipal owner, List<AclEntry> acl, boolean directory) {
        Objects.requireNonNull(acl, "acl");
        List<Exposure> found = administrators.contains(owner) ? new ArrayList<>() : ownerExposure(owner);
        if (acl.stream().noneMatch(entry -> entry.type() == AclEntryType.ALLOW)) {
            found.add(new Exposure.EmptyAcl());
        }
        for (AclEntry entry : acl) {
            if (entry.type() != AclEntryType.ALLOW || HARMLESS.containsAll(entry.permissions())) {
                continue;
            }
            Set<AclEntryPermission> excess = EnumSet.noneOf(AclEntryPermission.class);
            excess.addAll(entry.permissions());
            excess.removeAll(allowance(entry.principal(), directory));
            if (!excess.isEmpty()) {
                found.add(new Exposure.Principal(entry.principal().getName(), excess));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Judges permission bits.
     *
     * @param owner the owner of the path
     * @param mode the permission bits of the path
     * @return a wrong owner (where the owner is checked) first, then the mode when it has a bit for the group or for others; empty when the path keeps to the policy
     */
    public List<Exposure> judge(UserPrincipal owner, Set<PosixFilePermission> mode) {
        Objects.requireNonNull(mode, "mode");
        List<Exposure> found = ownerExposure(owner);
        if (mode.stream().anyMatch(bit -> !ownerBits().contains(bit))) {
            found.add(new Exposure.Mode(mode));
        }
        return List.copyOf(found);
    }

    private List<Exposure> ownerExposure(UserPrincipal owner) {
        Objects.requireNonNull(owner, "owner");
        List<Exposure> found = new ArrayList<>();
        if (ownerCheck == OwnerCheck.ONE_OF_OWNERS && !owners.contains(owner)) {
            found.add(new Exposure.NotOwner(owner.getName()));
        }
        return found;
    }

    private Set<AclEntryPermission> allowance(UserPrincipal principal, boolean directory) {
        if (owners.contains(principal) || administrators.contains(principal)) {
            return EnumSet.allOf(AclEntryPermission.class);
        }
        if (!readers.contains(principal)) {
            return Set.of();
        }
        return directory ? READ_FOLDER : READ_FILE;
    }

    static Set<PosixFilePermission> ownerBits() {
        return EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE);
    }
}
