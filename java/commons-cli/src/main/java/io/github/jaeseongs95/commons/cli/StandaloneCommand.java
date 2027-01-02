// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.shell.core.command.ParsedInput;

/**
 * Runs one {@link ShellCommand} without starting the application context: the same parser of the command line ({@link ArgvCommandParser}), the same refusals of the runner (a secret on
 * the command line, an option the command does not declare, the deprecation warnings), the same bundles ({@link CliMessages#of}) and the same exit codes
 * ({@link CliErrorTranslator}). A refusal is written to the warning stream of the output: its description and, for a usage error, the usage line of the command.
 *
 * <p>Only a command that reads no setting of the application and needs no bean of it runs here; the program decides which. A command line that names no command of the program is
 * refused here too ({@link #refuse}), with the list of every command.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StandaloneCommand {

    /**
     * Runs the command.
     *
     * @param command the command; the first operand of {@code args} is its name
     * @param args the whole command line
     * @param basenames the base names of the bundles of the program, in the order of {@code spring.messages.basename}
     * @param output where the command writes and where a refusal is reported
     * @param rules what the program brings of its own
     * @return the exit code ({@link ExitStatus})
     */
    public static int run(ShellCommand command, String[] args, List<String> basenames, CliOutput output, CliRules rules) {
        CliMessages messages = CliMessages.of(basenames, rules.phrases());
        return report(messages, List.of(command.name()), output, () -> {
            ParsedInput input = ArgvCommandParser.read(args);
            CliRunner.refuseSecrets(input, rules.secrets());
            CommandCall call = CommandCall.ofThisProcess(new StandardEnvironment(), StandardInput.ofProcess(), output, messages);
            CliRunner.dispatch(command, args, input, call, rules.deprecations());
        });
    }

    /**
     * Refuses a command line whose command the program does not have: a secret on it first, as the runner does, then the missing or the unknown word, with the usage line of every
     * command.
     *
     * @param program the program, whose commands the report lists
     * @param args the whole command line
     * @param output where the refusal is reported
     * @param rules what the program brings of its own
     * @return the exit code ({@link ExitStatus#USAGE})
     */
    public static int refuse(CliHelp.Program program, String[] args, CliOutput output, CliRules rules) {
        return report(CliMessages.of(program.basenames(), rules.phrases()), program.commands(), output, () -> {
            CliRunner.refuseSecrets(ArgvCommandParser.read(args), rules.secrets());
            throw new UsageException(ArgvCommandParser.commandWord(args).isEmpty() ? CliError.MISSING_COMMAND : CliError.UNKNOWN_COMMAND);
        });
    }

    /**
     * Refuses a command line with a secret on it, with the usage line of every command of the program.
     *
     * @param program the program, whose commands the report lists
     * @param args the whole command line
     * @param output where the refusal is reported
     * @param rules what the program brings of its own
     * @return the exit code ({@link ExitStatus#USAGE}, or {@link ExitStatus#SUCCESS} when no secret is on it)
     */
    public static int refuseSecrets(CliHelp.Program program, String[] args, CliOutput output, CliRules rules) {
        return report(CliMessages.of(program.basenames(), rules.phrases()), program.commands(), output,
                () -> CliRunner.refuseSecrets(ArgvCommandParser.read(args), rules.secrets()));
    }

    /** Runs the work and writes its refusal, if it is refused, to the warning stream of the output. */
    private static int report(CliMessages messages, List<? extends CommandName> commands, CliOutput output, Runnable work) {
        try {
            work.run();
            return ExitStatus.SUCCESS.code();
        } catch (CliException refusal) {
            return report(refusal, messages, commands, output);
        }
    }

    /**
     * Writes a refusal to the warning stream of the output.
     *
     * @param refusal the refusal
     * @param messages the texts
     * @param commands the names of the commands of the program, in the order of the usage text
     * @param output the output
     * @return the exit code of the refusal ({@link ExitStatus})
     */
    public static int report(CliException refusal, CliMessages messages, List<? extends CommandName> commands, CliOutput output) {
        CliErrorTranslator.Report report = CliErrorTranslator.withoutContext(messages, commands).translate(refusal);
        output.warn(report.description());
        if (report.action() != null) {
            output.warn(report.action());
        }
        return report.status().code();
    }
}
