// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Serial;

/**
 * A content whose digest is not the one a checksum list names for it ({@link ChecksumManifest#verifyDigest}). It is an {@link IOException} like the other failures of reading a
 * content, and its own type so that a mismatch is told apart from a file that could not be read.
 */
public final class ChecksumMismatchException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * A mismatch.
     *
     * @param message what did not match
     */
    public ChecksumMismatchException(String message) {
        super(message);
    }
}
