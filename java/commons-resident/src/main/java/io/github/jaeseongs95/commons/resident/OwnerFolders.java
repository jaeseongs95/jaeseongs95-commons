// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.securefiles.OwnedPath;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * The folders and empty files of a program that no other account can change. What is made gets the protection at creation; what is there already is used only when it is the
 * account's own ({@link OwnedPath}): what another account prepared is refused, never taken over.
 */
final class OwnerFolders {

    private OwnerFolders() {
    }

    /**
     * The folder and the parents that are missing. A path whose {@code ..} steps back over a link is refused. The folder itself is the account's own when it is already there; the
     * nearest folder above it that is there is the caller's choice and not looked at.
     */
    static void create(Path directory, PathProtection protection) throws IOException {
        PathGuards.requirePlainStepsBack(directory);
        Path normalized = directory.toAbsolutePath().normalize();
        List<Path> missing = new ArrayList<>();
        Path current = normalized;
        while (current != null && !Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
            missing.add(current);
            current = current.getParent();
        }
        if (missing.isEmpty()) {
            requireOwn(normalized);
        }
        for (int i = missing.size() - 1; i >= 0; i--) {
            make(missing.get(i), protection);
        }
    }

    /**
     * As {@link #create} for a folder below {@code base}: every folder between the two that is there is the account's own too, so nobody can put another folder in the place of one
     * of them. The base itself is the choice of the account and may be reached through a link; it is made when it is missing.
     */
    static void createBelow(Path base, Path directory, PathProtection protection) throws IOException {
        if (!directory.startsWith(base)) {
            throw new IllegalArgumentException("the folder is not below " + base + ": " + directory);
        }
        if (!Files.isDirectory(base)) {
            create(base, protection);
        }
        Path current = base;
        for (Path name : base.relativize(directory)) {
            current = current.resolve(name);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                requireOwn(current);
            } else {
                make(current, protection);
            }
        }
    }

    /** The file opened for writing, made if it is missing: the channel that holds a lock. A file that is there is the account's own, else anybody could hold the lock. */
    static FileChannel openLockFile(Path file, PathProtection protection) throws IOException {
        createIfMissing(file, protection);
        return FileChannel.open(file, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
    }

    /** An empty file at this path if there is none; a file that is there is the account's own. */
    static void createIfMissing(Path file, PathProtection protection) throws IOException {
        Path made = PinnedDirectory.real(file);
        try {
            Files.createFile(file, protection.creation(file, false));
        } catch (FileAlreadyExistsException existing) {
            OwnedPath.require(file);
            return;
        }
        settle(file, made, protection);
    }

    private static void make(Path directory, PathProtection protection) throws IOException {
        Path made = PinnedDirectory.real(directory);
        try {
            Files.createDirectory(directory, protection.creation(directory, true));
        } catch (FileAlreadyExistsException another) {
            // another process made it between the look and the creation
            requireOwn(directory);
            return;
        }
        settle(directory, made, protection);
    }

    /** Makes certain the protection of what was just made; what cannot be made private is deleted again, by the real path it had before it was made. */
    private static void settle(Path justMade, Path made, PathProtection protection) throws IOException {
        try {
            protection.settleNew(justMade);
        } catch (IOException | RuntimeException failure) {
            try {
                PinnedDirectory.discard(made);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static void requireOwn(Path directory) throws IOException {
        if (!PathGuards.requireNotLink(directory).isDirectory()) {
            throw new FileAlreadyExistsException(directory.toString());
        }
        OwnedPath.require(directory);
    }
}
