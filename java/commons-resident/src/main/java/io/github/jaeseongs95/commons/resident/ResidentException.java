// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Serial;

/**
 * The resident program cannot be reached, started or understood. The message says what failed in words for the user and holds no secret and no content of a call.
 */
public class ResidentException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * A failure.
     *
     * @param message what failed
     */
    public ResidentException(String message) {
        super(message);
    }

    /**
     * A failure with its cause.
     *
     * @param message what failed
     * @param cause why
     */
    public ResidentException(String message, Throwable cause) {
        super(message, cause);
    }
}
