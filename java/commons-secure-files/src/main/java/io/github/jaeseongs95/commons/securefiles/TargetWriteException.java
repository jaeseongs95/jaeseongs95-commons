// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** The file that a content was to land in ({@link FileLanding}) could not be prepared, written or put into place. A failure to read the content is never one of these. */
public final class TargetWriteException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    TargetWriteException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
