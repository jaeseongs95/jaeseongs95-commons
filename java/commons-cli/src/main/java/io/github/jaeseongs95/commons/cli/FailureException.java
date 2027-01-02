// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** The command line is fine but the work was refused or failed (exit code 1). */
public final class FailureException extends CliException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * A failure.
     *
     * @param code the reason
     * @param arguments the message parameters
     */
    public FailureException(ErrorKey code, String... arguments) {
        super(code, null, arguments);
    }

    /**
     * A failure with its cause.
     *
     * @param code the reason
     * @param cause the cause
     * @param arguments the message parameters
     */
    public FailureException(ErrorKey code, @Nullable Throwable cause, String... arguments) {
        super(code, cause, arguments);
    }
}
