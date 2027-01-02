// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;

import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;

/** A protection of a test that does something at the moment a new file is settled, before its content is written: a disk that fails, or another writer. */
@FunctionalInterface
interface SettledProtection extends PathProtection {

    void settled() throws IOException;

    @Override
    default FileAttribute<?>[] creation(Path path, boolean directory) {
        return new FileAttribute<?>[0];
    }

    @Override
    default Settlement settleNew(Path justMade) throws IOException {
        settled();
        return new Settlement(List.of(), false);
    }

    @Override
    default Settlement settleNewKeepingOwner(Path justMade) throws IOException {
        return settleNew(justMade);
    }

    @Override
    default List<Exposure> inspect(Path path, boolean directory) {
        throw new UnsupportedOperationException("a new file is only settled");
    }

    @Override
    default Settlement repair(Path path, boolean directory) {
        throw new UnsupportedOperationException("a new file is only settled");
    }

    @Override
    default Settlement enforce(Path path, boolean directory) {
        throw new UnsupportedOperationException("a new file is only settled");
    }
}
