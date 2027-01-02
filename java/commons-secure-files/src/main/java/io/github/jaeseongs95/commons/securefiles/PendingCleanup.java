// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

/**
 * A path just made that is discarded ({@link PinnedDirectory#discard}) unless {@link #keep} is called: used as a resource, it
 * goes after every failure, and a failure to discard it is added to that one.
 */
final class PendingCleanup implements AutoCloseable {

    private @Nullable Path path;

    PendingCleanup(Path path) {
        this.path = path;
    }

    void keep() {
        this.path = null;
    }

    @Override
    public void close() throws IOException {
        if (path != null) {
            PinnedDirectory.discard(path);
        }
    }
}
