// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The folder of a test is named through no link. */
@VeridgerKind("UNIT")
class RealPathTempDirFactoryTest {
    @TempDir
    Path folder;

    // TODO-CASE A temporary folder made below a folder that is named through a link is given by its real path.
    @Test
    void aFolderBelowALinkIsNamedByItsRealPath() throws IOException {
        Path real = Files.createDirectory(folder.resolve("real")).toRealPath();
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, real);

        try (RealPathTempDirFactory factory = new RealPathTempDirFactory(link)) {
            assertEquals(real, factory.create().getParent());
        }
    }
}
