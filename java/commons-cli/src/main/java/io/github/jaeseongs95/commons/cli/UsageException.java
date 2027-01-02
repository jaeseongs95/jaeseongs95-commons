// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serial;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * The command line itself is wrong (exit code 2). Once the command is known the exception carries it ({@link #command()}), so the report shows the usage line of that command only;
 * before that it has none and the report lists every command.
 */
public final class UsageException extends CliException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The command whose line was refused. */
    private final @Nullable CommandName command;

    /**
     * A refusal of the line.
     *
     * @param code the reason
     * @param arguments the message parameters
     */
    public UsageException(ErrorKey code, String... arguments) {
        super(code, null, arguments);
        this.command = null;
    }

    /**
     * A refusal of the line with its cause.
     *
     * @param code the reason
     * @param cause the cause
     * @param arguments the message parameters
     */
    public UsageException(ErrorKey code, @Nullable Throwable cause, String... arguments) {
        super(code, cause, arguments);
        this.command = null;
    }

    private UsageException(UsageException refusal, CommandName command) {
        super(refusal.code(), refusal.getCause(), refusal.arguments().toArray(String[]::new));
        this.command = command;
        setStackTrace(refusal.getStackTrace());
    }

    /**
     * The command whose command line was refused.
     *
     * @return the command, empty when none was known
     */
    public Optional<CommandName> command() {
        return Optional.ofNullable(command);
    }

    /**
     * The same refusal, known to belong to a command.
     *
     * @param refused the command
     * @return the refusal
     */
    public UsageException forCommand(CommandName refused) {
        return new UsageException(this, refused);
    }
}
