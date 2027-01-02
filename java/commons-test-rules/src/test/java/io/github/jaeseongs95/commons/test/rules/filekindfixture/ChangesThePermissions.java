// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

/** Sample of the rule about file system kinds: a filter that takes write access for others away, reading and setting the permissions directly. */
public final class ChangesThePermissions implements DirectoryStream.Filter<Path> {

    @Override
    public boolean accept(Path path) throws IOException {
        Set<PosixFilePermission> mode = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
        boolean open = mode.remove(PosixFilePermission.OTHERS_WRITE);
        Files.setPosixFilePermissions(path, mode);
        return open;
    }
}
