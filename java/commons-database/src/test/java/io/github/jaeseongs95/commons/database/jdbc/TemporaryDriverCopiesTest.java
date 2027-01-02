// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.process.ProcessAccount;

/** The default place of the private copies of driver jars. */
@VeridgerKind("UNIT")
class TemporaryDriverCopiesTest {
    // TODO-CASE 기본 드라이버 사본 폴더와 그 안의 파일은 소유자만 씀
    @Test
    void theFolderAndItsFilesAreForTheirOwnerAlone() throws IOException {
        DriverCopies copies = DriverCopies.temporaryFiles();
        Path folder = copies.newFolder();
        Path file = copies.newFile(folder, "driver.jar");
        try {
            OwnerOnly protection = new OwnerOnly(AccessPolicy.ownedBy(ProcessAccount.principal(folder.getFileSystem()), AccessPolicy.OwnerCheck.ONE_OF_OWNERS),
                    OwnerOnly.AdministratorEntries.REPLACE_WITH_POLICY);

            assertEquals(List.of(), protection.inspect(folder, true));
            // A file made by a plain create call has the access of the folder; its permission bits are the JDK's default, which the closed folder covers.
            if (folder.getFileSystem().supportedFileAttributeViews().contains("acl")) {
                assertEquals(List.of(), protection.inspect(file, false));
            }
        } finally {
            copies.discard(file);
            copies.discard(folder);
        }
    }
}
