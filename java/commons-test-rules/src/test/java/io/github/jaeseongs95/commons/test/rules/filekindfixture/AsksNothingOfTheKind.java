// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Sample of the rule about file system kinds that it must let pass: it reads the basic attributes and the owner, and holds a
 * mode as a value.
 */
public final class AsksNothingOfTheKind implements DirectoryStream.Filter<Path> {

    @Override
    public boolean accept(Path directory) throws IOException {
        Set<PosixFilePermission> missing = EnumSet.of(PosixFilePermission.OWNER_READ);
        if (Files.readAttributes(directory, BasicFileAttributes.class).isDirectory()) {
            missing.remove(PosixFilePermission.OWNER_READ);
        }
        return missing.isEmpty() && Objects.equals(Files.getOwner(directory), Files.getOwner(directory.toAbsolutePath()));
    }
}
