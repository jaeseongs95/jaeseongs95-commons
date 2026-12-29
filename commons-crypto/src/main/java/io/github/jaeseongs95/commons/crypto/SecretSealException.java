// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/** A sealed value could not be opened (wrong key, other name or data, tampered, unknown format) or the key store is unavailable. */
public final class SecretSealException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** SECRET_KEY_UNAVAILABLE or SECRET_UNREADABLE. */
    @Getter
    private final String code;

    public SecretSealException(String code, @Nullable Throwable cause) {
        super(code, cause);
        this.code = code;
    }

    public SecretSealException(String code) {
        this(code, null);
    }
}
