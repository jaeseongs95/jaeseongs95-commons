// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.aot;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.UserPrincipal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.AclAccess;
import io.github.jaeseongs95.commons.securefiles.OwnedPath;

/**
 * Whether a program can be trained by an account with more rights than its own: what the training start reads decides what that account runs, so none of it may be reached
 * through a link or be changeable by another account.
 */
public final class TrainingInputs {

    private TrainingInputs() {
    }

    /**
     * Looks at what a training start reads. A path that is not there is nothing to object to. A path is refused when it is a link or below one, when it cannot be looked at,
     * and when another account than the one of this process and the administrative ones can change it ({@link OwnedPath}). Where there are ACLs, the persons (never a group)
     * that {@code secretRoot} lets change its ACL may also own and change the paths below {@code settingsRoot} that are looked at: an installation can make the secrets the
     * installing user's, who is no one else to a process that runs with the rights of the system.
     *
     * @param settingsRoot the folder of the settings, which only an administrator may change: only then does it say who installed the secrets
     * @param secretRoot the folder of the secrets
     * @param files further files and folders that the start reads by their names
     * @param trees folders of which the start reads every file, also of the folders below
     * @return the path that is refused and why, never anything that a file holds; empty when nothing speaks against the training
     * @throws IOException when a path cannot be read for a reason that names no path
     */
    public static Optional<String> refusal(Path settingsRoot, Path secretRoot, List<Path> files, List<Path> trees) throws IOException {
        try {
            requireUnchangeable(settingsRoot, Set.of());
            Set<UserPrincipal> installers = installers(secretRoot);
            requireUnchangeable(secretRoot, installers);
            for (Path file : files) {
                requireUnchangeable(file, installers);
            }
            for (Path folder : trees) {
                // the folder before it is listed: a link in its place is refused, not walked
                if (requireUnchangeable(folder, installers).filter(BasicFileAttributes::isDirectory).isPresent()) {
                    for (Path path : tree(folder)) {
                        requireUnchangeable(path, installers);
                    }
                }
            }
        } catch (FileSystemException refused) {
            return Optional.of(describe(refused));
        }
        return Optional.empty();
    }

    /** The path and what speaks against it. */
    static String describe(FileSystemException refused) {
        String reason = refused.getReason();
        return refused.getFile() + ": " + (reason != null ? reason : refused.getClass().getSimpleName());
    }

    /** {@code folder} and all below it; a part that cannot be listed fails as every other access does. */
    static List<Path> tree(Path folder) throws IOException {
        try (Stream<Path> paths = Files.walk(folder)) {
            return paths.toList();
        } catch (UncheckedIOException unlisted) {
            throw unlisted.getCause();
        }
    }

    private static Optional<BasicFileAttributes> requireUnchangeable(Path path, Set<UserPrincipal> alsoOwn) throws IOException {
        Optional<BasicFileAttributes> there = PathGuards.attributesIfPresent(path, LinkOption.NOFOLLOW_LINKS);
        if (there.isPresent()) {
            PathGuards.requireNoLinkAncestors(path);
            OwnedPath.require(path, alsoOwn);
        }
        return there;
    }

    private static Set<UserPrincipal> installers(Path secrets) throws IOException {
        Set<UserPrincipal> installers = new LinkedHashSet<>();
        if (Files.isDirectory(secrets, LinkOption.NOFOLLOW_LINKS) && FileKind.of(secrets).orElse(null) == FileKind.ACL) {
            for (AclEntry entry : AclAccess.read(secrets)) {
                if (entry.type() == AclEntryType.ALLOW && entry.permissions().contains(AclEntryPermission.WRITE_ACL)
                        && !entry.flags().contains(AclEntryFlag.INHERIT_ONLY) && !(entry.principal() instanceof GroupPrincipal)) {
                    installers.add(entry.principal());
                }
            }
        }
        return installers;
    }
}
