// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static io.github.jaeseongs95.commons.crypto.LocalPrivateStorage.ReadCheck.NONE;

import java.io.IOException;
import java.nio.file.Path;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;

/** The storage the tests build: private to the account that owns what this process makes where the test works. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TestStorages {
    static final String PROBE = ".test-owner-";
    static final int MAX_BYTES = 64 * 1024;

    static OwnerOnly ownerOnly(Path inside) throws IOException {
        return new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(inside, PROBE), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    /** A storage that reads what exists as it is. */
    static LocalPrivateStorage trusting(Path inside) throws IOException {
        return new LocalPrivateStorage(ownerOnly(inside), NONE, MAX_BYTES, PinnedDirectory::fileKey);
    }
}
