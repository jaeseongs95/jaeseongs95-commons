// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** A path that {@link OwnFiles} refuses because of what stands there. It is told apart from a failure of the disk, which is another {@link IOException}. */
public final class UnsafePathException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Why a path is refused. */
    public enum Reason {
        /** A link or another reparse point stands where a stored file belongs. */
        LINK_IN_STORAGE,
        /** The folder that holds a stored file is not a real folder: a link, a junction or a file. */
        FOLDER_NOT_OWN,
        /** A file that has to be there is not. */
        FILE_MISSING,
        /** A stored file is not a regular file. */
        FILE_EXPECTED_NOT_LINK,
        /** A file belongs where something else is. */
        FILE_EXPECTED_NOT_DIRECTORY,
        /** A folder that has to be there is not. */
        DIRECTORY_MISSING,
        /** A folder belongs where something else is. */
        DIRECTORY_EXPECTED_NOT_FILE,
        /** A key folder or a key file leads into the storage. */
        KEYS_IN_STORAGE,
        /** A path that was just made stays open to another account; the cause says how. */
        NEW_PATH_EXPOSED,
        /** The volume can protect no file; the cause says so. */
        NO_PROTECTION
    }

    /** Why the path is refused. */
    private final Reason reason;

    UnsafePathException(Reason reason, Path path) {
        this(reason, path, null);
    }

    UnsafePathException(Reason reason, Path path, @Nullable Throwable cause) {
        super(Objects.requireNonNull(reason, "reason") + ": " + path, cause);
        this.reason = reason;
    }

    /**
     * Returns why the path is refused.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
