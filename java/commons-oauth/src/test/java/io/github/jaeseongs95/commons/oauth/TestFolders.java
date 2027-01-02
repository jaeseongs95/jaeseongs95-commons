// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.PrivateRecordFolder;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccounts;
import tools.jackson.databind.json.JsonMapper;

/** Token caches in folders of a test. */
final class TestFolders {

    static final int MAX_RECORD_BYTES = 64 * 1024;
    static final Duration LOCK_WAIT = Duration.ofMinutes(6);

    private TestFolders() {
    }

    /** The folder {@code <home>/program/oauth}; the home is made in {@code root} when it is not there. */
    static Path directory(Path root, String home) throws IOException {
        return Files.createDirectories(root.resolve(home)).resolve("program").resolve("oauth");
    }

    static TokenCache cache(Path directory, PathProtection protection, Duration lockWait) throws IOException {
        return new TokenCache(new PrivateRecordFolder(directory, protection, Files.getOwner(directory.getParent().getParent()), WellKnownAccounts.host()),
                JsonMapper.builder().build(), lockWait, MAX_RECORD_BYTES);
    }

    static TokenCache cache(Path directory) throws IOException {
        return cache(directory, new FileProtection.Unprotected(), LOCK_WAIT);
    }
}
