// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.PrintWriter;
import java.io.Writer;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.shell.core.InputReader;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.CommandExecutionException;
import org.springframework.shell.core.command.CommandExecutor;
import org.springframework.shell.core.command.CommandRegistry;

/** One command line, run by Spring Shell: its parser reads it and its executor finds the command and runs it. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SingleCommandShell {

    /** Runs a command with what its program hands it. */
    static void run(ShellCommand command, CommandCall call, String... words) {
        run(new CallRegistry(command, call), words);
    }

    /** Runs the command of {@code commands} that the words name; the caller has checked that there is one. What the command throws is thrown as it is, so that a refusal keeps its exit code. */
    static void run(CommandRegistry commands, String... words) {
        // the parser holds the words, so the input is empty; no command writes to the writer of the shell or reads from its reader: each has the output and the input that its
        // program gave it
        var context = new CommandContext(new ArgvCommandParser(commands, words).parse(""), commands, new PrintWriter(Writer.nullWriter()), new InputReader() {
        });
        try {
            new CommandExecutor(commands).execute(context);
        } catch (CommandExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw failed;
        }
    }
}
