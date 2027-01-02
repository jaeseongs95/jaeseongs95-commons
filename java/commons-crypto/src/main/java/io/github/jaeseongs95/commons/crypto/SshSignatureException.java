// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** A signature that {@link SshSignatureVerifier} refuses. The message says why in words, {@link #reason()} for a caller that words it its own way. */
public final class SshSignatureException extends IOException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why a signature is refused. */
    public enum Reason {
        /** The signature file is empty or larger than the verifier reads. */
        UNUSABLE_SIZE("is missing or has an unusable size"),
        /** The file is no armored SSH signature, or its content cannot be taken apart or used. */
        MALFORMED("is malformed or invalid"),
        /** The magic bytes or the version of the format are unknown. */
        MAGIC_VERSION("has an unknown magic or version"),
        /** There are bytes after the signature. */
        TRAILING_DATA("has data after the signature"),
        /** The reserved field is not empty. */
        RESERVED("has data in the reserved field"),
        /** The signature was made with another key than the pinned one. */
        OTHER_KEY("is not from the pinned key"),
        /** The signature was made in another namespace. */
        OTHER_NAMESPACE("is not in the expected namespace"),
        /** The message was hashed with another algorithm than SHA-256 or SHA-512. */
        UNSUPPORTED_HASH("uses an unsupported hash"),
        /** The signature inside is no Ed25519 signature. */
        NOT_ED25519("is not an Ed25519 signature"),
        /** The signature is not one of this message. */
        MISMATCH("does not match the message");

        private final String words;

        Reason(String words) {
            this.words = words;
        }
    }

    /** Why the signature is refused. */
    private final Reason reason;

    SshSignatureException(Reason reason) {
        this(reason, null);
    }

    SshSignatureException(Reason reason, @Nullable Throwable cause) {
        super("SSH signature " + Objects.requireNonNull(reason, "reason").words, cause);
        this.reason = reason;
    }

    /**
     * Returns why the signature is refused.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
