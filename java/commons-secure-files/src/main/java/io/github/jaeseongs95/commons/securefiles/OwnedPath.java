// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.process.ProcessAccount;

/**
 * Whether a file or a folder that is already there can be used as one's own: it belongs to the account of this process and no other
 * account can change it. That others may read it is not looked at here; what must be secret is made owner-only when it is created
 * ({@link FileProtection}).
 *
 * <p>Where there are ACLs, the system and the group of the administrators count as the account itself: a program that runs with the
 * rights of an administrator leaves files that belong to the group, folders inherit entries for both, and both can take any file.
 * On a volume with neither POSIX permissions nor ACLs there is nothing to compare, so only links are refused.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OwnedPath {

    private static final String FOREIGN = "it does not belong to the account that runs this program";
    private static final String OPEN = "another account can change it";

    /**
     * Refuses {@code path} when it is a link or a reparse point ({@link PathGuards.LinkException}), belongs to another account or
     * can be changed by one ({@link FileSystemException} with the reason).
     *
     * @param path the file or folder
     * @throws java.nio.file.NoSuchFileException when there is nothing at the path
     * @throws IOException                       when the path is refused or cannot be read
     */
    public static void require(Path path) throws IOException {
        require(path, Set.of());
    }

    /**
     * As {@link #require(Path)}, and where there are ACLs the accounts of {@code alsoOwn} count as the account itself too. With
     * POSIX permissions they count for nothing.
     *
     * @param path    the file or folder
     * @param alsoOwn further accounts that may own and change the path
     * @throws java.nio.file.NoSuchFileException when there is nothing at the path
     * @throws IOException                       when the path is refused or cannot be read
     */
    public static void require(Path path, Set<UserPrincipal> alsoOwn) throws IOException {
        require(path, ProcessAccount.name().orElse(null), alsoOwn, null);
    }

    /**
     * As {@link #require(Path, Set)} for the process of {@code account} ({@code null}: not known) on a host with these well-known
     * accounts ({@code null}: the ones of this host, which are asked for only when a path has an ACL).
     */
    static void require(Path path, @Nullable String account, Set<UserPrincipal> alsoOwn,
            @Nullable WellKnownAccounts accounts) throws IOException {
        PathGuards.requireNotLink(path);
        // the views are asked first: the volume, which costs more to look up, is of interest only when something speaks against
        // the path (a volume without permissions and ACLs answers with made-up ones)
        String reason = refusal(path, account, alsoOwn, accounts);
        if (reason != null && FileKind.of(path).isPresent()) {
            throw new FileSystemException(path.toString(), null, reason);
        }
    }

    private static @Nullable String refusal(Path path, @Nullable String account, Set<UserPrincipal> alsoOwn,
            @Nullable WellKnownAccounts accounts) throws IOException {
        PosixFileAttributeView posix = posixView(path);
        if (posix != null) {
            PosixFileAttributes attributes = posix.readAttributes();
            if (!Objects.equals(account, attributes.owner().getName())) {
                return FOREIGN;
            }
            Set<PosixFilePermission> mode = attributes.permissions();
            return mode.contains(PosixFilePermission.GROUP_WRITE) || mode.contains(PosixFilePermission.OTHERS_WRITE) ? OPEN : null;
        }
        AclFileAttributeView view = aclView(path);
        if (view == null) {
            return null;
        }
        return aclRefusal(view.getOwner(), view.getAcl(), account, alsoOwn,
                accounts == null ? WellKnownAccounts.host() : accounts);
    }

    /**
     * The judgment of {@link AccessPolicy} for this question: the accounts that count as one's own are the owners, which may do
     * anything, and every other account of the list is a reader of a folder, which may look but change nothing.
     */
    private static @Nullable String aclRefusal(UserPrincipal owner, List<AclEntry> acl, @Nullable String account,
            Set<UserPrincipal> alsoOwn, WellKnownAccounts accounts) throws IOException {
        Set<UserPrincipal> own = new LinkedHashSet<>();
        Set<UserPrincipal> others = new LinkedHashSet<>();
        Set<UserPrincipal> named = new LinkedHashSet<>();
        named.add(owner);
        for (AclEntry entry : acl) {
            named.add(entry.principal());
        }
        for (UserPrincipal principal : named) {
            if (Objects.equals(account, principal.getName()) || alsoOwn.contains(principal)
                    || accounts.isAdministrative(principal)) {
                own.add(principal);
            } else {
                others.add(principal);
            }
        }
        List<Exposure> found = new AccessPolicy(own, others, Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS).judge(owner, acl, true);
        if (found.isEmpty()) {
            return null;
        }
        return found.getFirst() instanceof Exposure.NotOwner ? FOREIGN : OPEN;
    }

    @NullUnmarked
    private static @Nullable PosixFileAttributeView posixView(Path path) {
        return Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    @NullUnmarked
    private static @Nullable AclFileAttributeView aclView(Path path) {
        return Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }
}
