// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.function.Supplier;

/** Sample of the rule about file system kinds: makes the creation attribute of a mode. */
public final class MakesAPermissionAttribute implements Supplier<FileAttribute<?>> {

    @Override
    public FileAttribute<?> get() {
        return PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
    }
}
