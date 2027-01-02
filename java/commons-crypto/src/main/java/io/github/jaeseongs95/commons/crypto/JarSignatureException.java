// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** A jar that {@link ReleaseJarSignature} does not accept, with the reason. */
public class JarSignatureException extends IOException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why a jar was refused. */
    public enum Refusal {
        /** The jar is not wholly signed by one certificate, or does not match its signature. */
        NOT_SIGNED,
        /** The jar is signed by another certificate than the expected one. */
        OTHER_SIGNER
    }

    /** Structured reason why the jar was refused. */
    private final Refusal refusal;

    /**
     * Creates a signature refusal exception without a cause.
     *
     * @param refusal the structured refusal reason
     * @param message detail message describing the failure
     */
    public JarSignatureException(Refusal refusal, String message) {
        super(message);
        this.refusal = refusal;
    }

    /**
     * Creates a signature refusal exception with an optional cause.
     *
     * @param refusal the structured refusal reason
     * @param message detail message describing the failure
     * @param cause   optional underlying cause
     */
    public JarSignatureException(Refusal refusal, String message, @Nullable Throwable cause) {
        super(message, cause);
        this.refusal = refusal;
    }

    /**
     * Returns the structured refusal reason.
     *
     * @return the refusal category
     */
    public Refusal refusal() {
        return refusal;
    }
}
