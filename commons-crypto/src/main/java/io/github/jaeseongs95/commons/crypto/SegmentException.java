// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/** A segment of an encrypted file could not be made or read. */
public final class SegmentException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The kind of the failure. */
    @Getter
    private final SegmentFailure failure;
    /**
     * For {@link SegmentFailure#CORRUPTED} a fixed word for what is wrong ({@code file-missing}, {@code file-short}, {@code segment-boundary}, {@code segment-length},
     * {@code segment-short}, {@code segment-tag}); null otherwise.
     */
    @Getter
    private final @Nullable String reason;

    private SegmentException(SegmentFailure failure, @Nullable String reason, @Nullable Throwable cause) {
        super(reason == null ? failure.name() : failure.name() + ": " + reason, cause);
        this.failure = failure;
        this.reason = reason;
    }

    static SegmentException corrupted(String reason) {
        return corrupted(reason, null);
    }

    static SegmentException corrupted(String reason, @Nullable Throwable cause) {
        return new SegmentException(SegmentFailure.CORRUPTED, reason, cause);
    }

    static SegmentException cipherFailed(Throwable cause) {
        return new SegmentException(SegmentFailure.CIPHER_FAILED, null, cause);
    }
}
