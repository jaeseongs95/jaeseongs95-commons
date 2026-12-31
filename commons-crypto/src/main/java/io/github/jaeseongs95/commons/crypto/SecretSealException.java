// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** A sealed value could not be opened (wrong key, other name or data, tampered, unknown format) or the key store is unavailable. */
public final class SecretSealException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why sealing or opening failed. */
    private final SecretSealFailure failure;

    /**
     * Creates an exception for the given sealing failure and underlying cause.
     *
     * @param failure the structured reason for the failure
     * @param cause the underlying cause, or {@code null}
     * @throws NullPointerException when {@code failure} is {@code null}
     */
    public SecretSealException(SecretSealFailure failure, @Nullable Throwable cause) {
        super(Objects.requireNonNull(failure, "failure").name(), cause);
        this.failure = failure;
    }

    /**
     * Creates an exception for the given sealing failure without an underlying cause.
     *
     * @param failure the structured reason for the failure
     * @throws NullPointerException when {@code failure} is {@code null}
     */
    public SecretSealException(SecretSealFailure failure) {
        this(failure, null);
    }

    /**
     * Returns why sealing or opening failed.
     *
     * @return the structured {@link SecretSealFailure}
     */
    public SecretSealFailure failure() {
        return failure;
    }
}
