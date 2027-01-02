// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Serial;

/**
 * The program did not take the request: nothing listens at its address (it ended, or is ending), or it does not know the secret (another program replaced it since the address was
 * read). Nothing was processed, so asking again after finding the program anew is safe; no other failure of a call is asked again.
 */
public final class ResidentUnreachableException extends ResidentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * A request that was not taken.
     *
     * @param message what failed
     */
    public ResidentUnreachableException(String message) {
        super(message);
    }

    /**
     * A request that was not taken, with its cause.
     *
     * @param message what failed
     * @param cause why
     */
    public ResidentUnreachableException(String message, Throwable cause) {
        super(message, cause);
    }
}
