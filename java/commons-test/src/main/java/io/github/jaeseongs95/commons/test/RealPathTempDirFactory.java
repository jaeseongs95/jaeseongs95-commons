// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDirFactory;

/**
 * Makes the folder of a {@code @TempDir} and names it by its real path. The default temporary folder of a host may be named through a link (macOS does, and so does a moved folder of Windows),
 * which code that refuses a link above a path then refuses. A module takes this factory for every test with
 * {@code junit.jupiter.tempdir.factory.default} in its {@code junit-platform.properties}
 * (<a href="https://docs.junit.org/current/user-guide/#writing-tests-built-in-extensions-TempDirectory">JUnit, the TempDirectory extension</a>).
 */
public final class RealPathTempDirFactory implements TempDirFactory {
    private final Path parent;

    /** A factory of folders in the default temporary folder. */
    public RealPathTempDirFactory() {
        this(Path.of(System.getProperty("java.io.tmpdir")));
    }

    RealPathTempDirFactory(Path parent) {
        this.parent = parent;
    }

    @Override
    public Path createTempDirectory(AnnotatedElementContext elementContext, ExtensionContext extensionContext) throws IOException {
        return create();
    }

    Path create() throws IOException {
        return Files.createTempDirectory(parent, "junit-").toRealPath();
    }
}
