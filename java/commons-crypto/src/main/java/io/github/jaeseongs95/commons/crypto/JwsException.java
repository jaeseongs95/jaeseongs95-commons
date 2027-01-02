// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;
import java.util.Objects;

/** A compact JWS that was refused. The message is the reason only: it never carries the token, a signature or key material. */
public final class JwsException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why the text was refused. */
    private final JwsFailure failure;

    JwsException(JwsFailure failure) {
        super(Objects.requireNonNull(failure, "failure").name());
        this.failure = failure;
    }

    /**
     * Returns why the text was refused.
     *
     * @return the reason
     */
    public JwsFailure failure() {
        return failure;
    }
}
