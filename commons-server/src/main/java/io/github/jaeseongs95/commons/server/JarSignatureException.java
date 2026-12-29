// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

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

    private final Refusal refusal;

    public JarSignatureException(Refusal refusal, String message) {
        super(message);
        this.refusal = refusal;
    }

    public JarSignatureException(Refusal refusal, String message, @Nullable Throwable cause) {
        super(message, cause);
        this.refusal = refusal;
    }

    public Refusal refusal() {
        return refusal;
    }
}
