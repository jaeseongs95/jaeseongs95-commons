// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.Set;

import org.springframework.shell.core.command.Command;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.CommandOption;
import org.springframework.shell.core.command.ExitStatus;

/**
 * One command of a program, a {@link Command} of Spring Shell; a program with a context finds every implementation as a bean. The parser ({@link ArgvCommandParser}) and the executor
 * of Spring Shell run it, after {@link CliRunner} has refused what the program refuses.
 */
public interface ShellCommand extends Command {

    /**
     * The name of the command, one of the list of its program.
     *
     * @return the name
     */
    CommandName name();

    /**
     * The names of the options of this command ({@code --name=value}, a single word without a dot). Every other option of that form is refused by the runner; an option with a dot in
     * its name is a Spring property and passes, unless it carries a secret ({@link CommandLineSecrets}).
     *
     * @return the names
     */
    default Set<String> options() {
        return Set.of();
    }

    /**
     * Does the work.
     *
     * @param context the words after the command name and the options of the line ({@link CliOptions} reads them); a refusal is thrown as a {@link CliException}
     * @param call what the program that a person or a script started hands the command besides the command line
     */
    void run(CommandContext context, CommandCall call);

    @Override
    default String getName() {
        return name().cliName();
    }

    @Override
    default List<CommandOption> getOptions() {
        return options().stream().sorted().map(option -> CommandOption.with().longName(option).build()).toList();
    }

    /** The registry of a context of a command holds the call of the command ({@link CallRegistry}). */
    @Override
    default ExitStatus execute(CommandContext context) {
        run(context, ((CallRegistry) context.commandRegistry()).call());
        return ExitStatus.OK;
    }
}
