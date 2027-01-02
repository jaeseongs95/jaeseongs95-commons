// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.Set;

import org.springframework.shell.core.command.CommandRegistry;

/**
 * The registry of one execution: the command that runs, and what its program hands it. Spring Shell makes the context of a command itself, and the registry is the part of it that
 * comes from here. A test that runs a command makes its context with one.
 */
public final class CallRegistry extends CommandRegistry {

    private final CommandCall call;

    /**
     * The registry of one command.
     *
     * @param command the command
     * @param call what the program hands it
     */
    public CallRegistry(ShellCommand command, CommandCall call) {
        super(Set.of(command));
        this.call = call;
    }

    /**
     * What the program hands the command.
     *
     * @return the call
     */
    public CommandCall call() {
        return call;
    }
}
