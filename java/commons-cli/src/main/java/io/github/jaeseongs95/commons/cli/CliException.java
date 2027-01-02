// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serial;
import java.util.List;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * A command was refused. The three permitted kinds decide the exit code in {@link CliErrorTranslator}. The arguments are message parameters (paths, modes) and never a secret value
 * or text that a person typed.
 */
public abstract sealed class CliException extends RuntimeException permits UsageException, FailureException, OperatorStepException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The reason. */
    @Getter
    private final ErrorKey code;
    private final String[] arguments;

    CliException(ErrorKey code, @Nullable Throwable cause, String[] arguments) {
        super(code.name(), cause);
        this.code = code;
        this.arguments = arguments.clone();
    }

    /**
     * The message parameters.
     *
     * @return the parameters
     */
    public List<String> arguments() {
        return List.of(arguments);
    }
}
