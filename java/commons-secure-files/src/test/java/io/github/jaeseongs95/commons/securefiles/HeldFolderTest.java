// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("UNIT")
class HeldFolderTest {

    // TODO-CASE a folder that was held while it was open gets its private mode again when it lets nobody in, and a link and a file are not held
    @Test
    void aClosedFolderIsReopened(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("closed"));
        boolean modes = FilesFixtures.hostKind() == FileKind.POSIX;

        try (HeldFolder held = HeldFolder.open(folder)) {
            if (modes) {
                Files.setPosixFilePermissions(folder, Set.of());
            }
            held.makePrivate();
        }

        if (modes) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder))).isEqualTo(FileModes.PRIVATE_DIRECTORY);
        }
        Path file = Files.createFile(temp.resolve("file"));
        Path link = temp.resolve("link");
        LinkFixtures.directoryLink(link, folder);
        for (Path refused : new Path[] {file, link}) {
            assertThatThrownBy(() -> HeldFolder.open(refused).close()).isInstanceOf(FileSystemException.class);
        }
    }
}
