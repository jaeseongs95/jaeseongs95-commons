// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;

/** Sample of the rule about file system kinds: reads the attributes of a kind of file system with readAttributes. */
public final class ReadsTheAttributes implements DirectoryStream.Filter<Path> {

    @Override
    public boolean accept(Path path) throws IOException {
        return Files.readAttributes(path, DosFileAttributes.class).isReadOnly()
                || !Files.readAttributes(path, PosixFileAttributes.class).permissions().contains(PosixFilePermission.OWNER_WRITE);
    }
}
