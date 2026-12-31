// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.OwnerOnly;

/**
 * An account of the file system other than the owner of what the tests create, for the tests that give another account access to a path. It is found as the owner of a place that every
 * machine has (the root of the drive, the JDK's own folder, the folder of temporary files): the system made that principal from a SID, so no account is looked up by a name that a
 * localized system spells differently ({@code BUILTIN\Users} is {@code VORDEFINIERT\Benutzer} on a German Windows). A machine on which all of those belong to the user has no other
 * account to give, and a test that needs one says so and does not run.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AnotherAccount {
    /**
     * @param inside a folder that exists, in the file store that the test works in; the owner of a new file there is the account to differ from
     */
    public static Optional<UserPrincipal> other(Path inside) throws IOException {
        UserPrincipal mine = OwnerOnly.ownerOfNewFiles(inside.resolve("probe"), ".test-owner-");
        List<Path> places = List.of(inside.toAbsolutePath().getRoot(), Path.of(System.getProperty("java.home")), Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().getRoot());
        for (Path place : places) {
            if (place != null && Files.exists(place)) {
                UserPrincipal owner = Files.getOwner(place);
                if (!owner.equals(mine)) {
                    return Optional.of(owner);
                }
            }
        }
        return Optional.empty();
    }
}
