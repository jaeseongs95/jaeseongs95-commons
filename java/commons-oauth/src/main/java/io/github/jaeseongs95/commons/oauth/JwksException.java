// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** The keys of an issuer cannot be had. The message says why, for a log; it holds no token. */
public final class JwksException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    JwksException(String message) {
        super(message);
    }

    JwksException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
