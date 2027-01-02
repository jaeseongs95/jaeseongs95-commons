// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** Why a {@link SecretInput} gave no secret. Neither the message nor the cause holds a byte of the input; what is shown to a person is the caller's. */
public final class SecretInputException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The reasons for which no secret is read. */
    public enum Reason {
        /** The process has no interactive terminal. */
        NO_TERMINAL,
        /** The line is longer than the limit of the caller. */
        TOO_LONG,
        /** The bytes are no UTF-8. */
        NOT_UTF8,
        /** The stream failed. */
        STDIN_FAILED
    }

    /** The reason. */
    private final Reason reason;
    /** The simple class name of the failure of the stream, or {@code null}. */
    private final @Nullable String failureType;

    SecretInputException(Reason reason) {
        super("No secret was read: " + reason);
        this.reason = reason;
        this.failureType = null;
    }

    /** A failed stream. The text of its exception may hold what was read, so only the types and stack traces are kept. */
    SecretInputException(Exception failure) {
        super("No secret was read: " + Reason.STDIN_FAILED, SafeFailure.capture(failure));
        this.reason = Reason.STDIN_FAILED;
        this.failureType = failure.getClass().getSimpleName();
    }

    /**
     * Why no secret was read.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * The kind of failure of the stream.
     *
     * @return the simple class name of the exception when the reason is {@link Reason#STDIN_FAILED}, else {@code null}
     */
    public @Nullable String failureType() {
        return failureType;
    }
}
