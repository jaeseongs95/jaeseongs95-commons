// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathGuards;

/** The file an output of a command goes into ({@link ToolProcess.Capture#file}): the output may hold secrets, so the file is its owner's alone before the tool writes to it. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class OutputFiles {
    /**
     * Makes {@code file} ready to be written. A plain file that only its owner may use is left to be written over. Anything else that holds bytes (a file open to others or of another
     * owner, a link to a file, nothing at all) gives way to a new file of the owner alone, so that the output never goes into a file that another account has open or can open. What
     * keeps no bytes (a device, a pipe) and a folder are left as they are.
     */
    static void prepare(Path file) throws IOException {
        if (PathGuards.attributesIfPresent(file).filter(there -> !there.isRegularFile()).isPresent()) {
            return;
        }
        OwnerOnly protection = new OwnerOnly(
                AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(file, ".output-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS),
                OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Optional<BasicFileAttributes> entry = PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS);
        if (entry.filter(BasicFileAttributes::isRegularFile).isPresent() && protection.inspect(file, false).isEmpty()) {
            return;
        }
        // A volume that cannot be protected is refused here, before anything is removed.
        FileAttribute<?>[] attributes = protection.creation(file, false);
        Files.deleteIfExists(file);
        Files.createFile(file, attributes);
        boolean settled = false;
        try {
            protection.settleNew(file);
            settled = true;
        } finally {
            if (!settled) {
                Files.deleteIfExists(file);
            }
        }
    }
}
