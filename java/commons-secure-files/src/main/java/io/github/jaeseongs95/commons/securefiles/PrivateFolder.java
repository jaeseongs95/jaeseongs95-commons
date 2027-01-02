// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * The folder of a program that only the accounts of its protection can reach, for the files with a secret in them. The kind of the
 * volume decides what is done with a folder that is there ({@link FileKind}, never the name of the operating system): where there
 * are permission bits it is only looked at, and refused when group or others can reach it or another account owns it; where there
 * are ACLs it is repaired, so that only the named accounts reach it, and refused when its owner is none of them, since an owner can
 * open it again at any time. A volume with neither is refused, as a private file cannot be made on it. Symbolic links, reparse
 * points and non-directories are always refused.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PrivateFolder {

    /**
     * Creates {@code directory} when it is not there and makes certain it is private. Nothing of a refused folder is changed. A
     * folder that this call created and that could not be made private is deleted again, so that no later run finds it and takes it
     * for a prepared one; a folder that was there stays.
     *
     * @param directory  the folder; its parent must be there
     * @param protection who may use it
     * @throws ExposedPathException when the folder stays open to another account, or another account owns it
     * @throws IOException          when the volume has neither permission bits nor ACLs, the path or a folder above it is a link,
     *                              the path is no folder, or a change fails
     */
    public static void ensure(Path directory, PathProtection protection) throws IOException {
        Objects.requireNonNull(protection, "protection");
        FileKind kind = FileKind.of(directory)
                .orElseThrow(() -> new IOException("the file system has neither POSIX permissions nor ACLs"));
        PathGuards.requireNoLinkAncestors(directory);
        Optional<BasicFileAttributes> existing = PathGuards.readPlainIfPresent(directory);
        if (existing.isPresent()) {
            if (!existing.orElseThrow().isDirectory()) {
                throw new FileSystemException(directory.toString(), null, "not a directory");
            }
            if (kind == FileKind.ACL) {
                protection.repair(directory);
            } else {
                List<Exposure> open = protection.inspect(directory);
                if (!open.isEmpty()) {
                    throw new ExposedPathException(directory, open);
                }
            }
            return;
        }
        Files.createDirectory(directory, protection.creation(directory, true));
        try {
            protection.settleNew(directory);
        } catch (IOException failure) {
            try {
                PinnedDirectory.discard(directory);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
