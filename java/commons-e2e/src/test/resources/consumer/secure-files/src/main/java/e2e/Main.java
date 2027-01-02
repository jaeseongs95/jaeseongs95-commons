// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.OwnedPath;
import io.github.jaeseongs95.commons.securefiles.PrivateFolder;

public final class Main {
    public static void main(String[] args) throws IOException {
        Path work = Files.createDirectories(Path.of("work")).toRealPath();
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(work.resolve("probe"), "e2e-owner-");
        AccessPolicy policy = AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        FileProtection protection = FileProtection.select(work, (_, _) -> policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING).orElseThrow();

        Path folder = work.resolve("private");
        PrivateFolder.ensure(folder, protection);
        Path file = folder.resolve("token");
        Files.createFile(file, protection.creation(file, false));
        protection.settleNew(file);
        // A folder that is there already is taken as it is.
        PrivateFolder.ensure(folder, protection);
        OwnedPath.require(folder);
        OwnedPath.require(file);

        System.out.println("e2e.folder.exposures=" + protection.inspect(folder, true));
        System.out.println("e2e.file.exposures=" + protection.inspect(file, false));
        System.out.println("e2e.inheritance.blocked=" + protection.enforce(folder, true).inheritanceBlocked());
    }
}
