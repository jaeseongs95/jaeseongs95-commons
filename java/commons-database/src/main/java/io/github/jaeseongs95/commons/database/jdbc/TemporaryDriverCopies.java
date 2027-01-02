// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.jaeseongs95.commons.securefiles.PrivateTemp;

/** {@link DriverCopies#temporaryFiles()}: a file made in the folder inherits that its owner alone uses it. */
final class TemporaryDriverCopies implements DriverCopies {
    @Override
    public Path newFolder() throws IOException {
        return PrivateTemp.directory("jdbc-driver-");
    }

    @Override
    public Path newFile(Path folder, String name) throws IOException {
        return Files.createFile(folder.resolve(name));
    }

    @Override
    public void discard(Path fileOrFolder) throws IOException {
        Files.deleteIfExists(fileOrFolder);
    }
}
