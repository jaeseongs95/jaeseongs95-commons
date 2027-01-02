// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Sample of the rule about file system kinds: setting the owner of a file. */
public final class SetsTheOwner implements DirectoryStream.Filter<Path> {

    @Override
    public boolean accept(Path path) throws IOException {
        Files.setOwner(path, path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("x"));
        return true;
    }
}
