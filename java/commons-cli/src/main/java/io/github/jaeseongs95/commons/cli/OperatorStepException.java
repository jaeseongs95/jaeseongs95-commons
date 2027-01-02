// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serial;

/**
 * The command stopped before it was done because a step that only the operator can do is missing, for example a privilege that is a statement of the database system (exit code 3).
 * The command says which step; what it had done stays done and running it again continues where it stopped.
 */
public final class OperatorStepException extends CliException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * A missing step.
     *
     * @param code the reason
     * @param arguments the message parameters
     */
    public OperatorStepException(ErrorKey code, String... arguments) {
        super(code, null, arguments);
    }
}
