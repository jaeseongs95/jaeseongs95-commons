// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.nio.file.FileSystem;
import java.util.function.Predicate;

/** Sample of the rule about file system kinds: asks the file system which attribute views it supports. */
public final class AsksTheViews implements Predicate<FileSystem> {

    @Override
    public boolean test(FileSystem fileSystem) {
        return fileSystem.supportedFileAttributeViews().contains("posix");
    }
}
