// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.springframework.shell.core.command.CommandOption;
import org.springframework.shell.core.command.CommandRegistry;
import org.springframework.shell.core.command.ParsedInput;

/**
 * Dispatches the first operand of a command line to its {@link ShellCommand}. An option that is neither a Spring property (a dot in its name), a Boot flag nor declared by the command
 * is refused (UNKNOWN_OPTION), so a mistyped option never passes silently. An option that carries a secret ({@link CommandLineSecrets}) is refused before any command runs
 * (SECRET_ON_COMMAND_LINE): a secret on the command line is visible in the process list and the shell history. A refusal is thrown as a {@link CliException}; Boot maps it to the exit
 * code ({@link CliExitCodeMapper}) and reports it ({@link CliFailureAnalyzer}). A deprecated command or option ({@link CliDeprecations}) still runs, after a warning on standard error
 * that names the release that deprecated it, the major version that removes it and its replacement.
 */
public class CliRunner {

    /**
     * The two options of Spring Boot itself that have no dot ({@code --debug}, {@code --trace}); see
     * <a href="https://docs.spring.io/spring-boot/reference/features/logging.html">Spring Boot logging</a> (console output).
     */
    private static final Set<String> BOOT_FLAGS = Set.of("debug", "trace");

    private final CommandRegistry commands;
    private final CommandLineSecrets secrets;
    private final CliDeprecations<?> deprecations;

    /**
     * The commands of the program by their word on the command line. Every constant of the enum of command names that the commands are of needs its command: one that has none stops
     * the start and names the command.
     */
    CliRunner(List<ShellCommand> available, CommandLineSecrets secrets, CliDeprecations<?> deprecations) {
        this.secrets = secrets;
        this.deprecations = deprecations;
        this.commands = new CommandRegistry(Set.copyOf(available));
        for (ShellCommand command : available) {
            if (command.name() instanceof Enum<?> name) {
                for (Object known : name.getDeclaringClass().getEnumConstants()) {
                    if (commands.getCommandByName(((CommandName) known).cliName()) == null) {
                        throw new IllegalStateException("No Command bean for " + known);
                    }
                }
            }
        }
    }

    /**
     * Runs the command that a command line names, for the program that the call is of.
     *
     * @param words the words of the line
     * @param call what that program hands the command
     * @throws CliException when the line or the command is refused
     */
    public void run(String[] words, CommandCall call) {
        ParsedInput input = ArgvCommandParser.read(words);
        refuseSecrets(input, secrets);
        String word = ArgvCommandParser.commandWord(words).orElseThrow(() -> new UsageException(CliError.MISSING_COMMAND));
        ShellCommand target = (ShellCommand) Optional.ofNullable(commands.getCommandByName(word)).orElseThrow(() -> new UsageException(CliError.UNKNOWN_COMMAND));
        dispatch(target, words, input, call, deprecations);
    }

    /** Runs the command that the words name: refuses an option it does not declare, warns of what is deprecated, and has Spring Shell run it. */
    static void dispatch(ShellCommand target, String[] words, ParsedInput input, CommandCall call, CliDeprecations<?> deprecations) {
        CommandName command = target.name();
        try {
            for (String option : ArgvCommandParser.optionNames(input)) {
                if (!option.contains(".") && !BOOT_FLAGS.contains(option) && !target.options().contains(option)) {
                    throw new UsageException(CliError.UNKNOWN_OPTION);
                }
            }
            warnDeprecated(command, input, call, deprecations);
            SingleCommandShell.run(target, call, words);
        } catch (UsageException refusal) {
            // from here on the command is known: the report shows its usage line only (no word and an unknown word, above, are the only refusals without a command: there the
            // user has to choose one, so the whole list is shown)
            throw refusal.forCommand(command);
        }
    }

    /** A warning for the command and for each of its options (in the order of their names) that is deprecated. */
    private static <K> void warnDeprecated(CommandName command, ParsedInput input, CommandCall call, CliDeprecations<K> deprecations) {
        CliOutput output = call.output();
        CliMessages messages = call.messages();
        String name = command.cliName();
        deprecations.list().find(deprecations.commandKind(), name).ifPresent(deprecated -> output.warn(messages.get("deprecated.cli-command", name,
                deprecated.since().toString(), Integer.toString(deprecated.removedIn()), deprecated.replacement())));
        ArgvCommandParser.optionNames(input).forEach(option -> deprecations.list().find(deprecations.optionKind(), name + " --" + option)
                .ifPresent(deprecated -> output.warn(messages.get("deprecated.cli-option", "--" + option, name, deprecated.since().toString(),
                        Integer.toString(deprecated.removedIn()), deprecated.replacement()))));
    }

    /** The refusal names what {@link CommandLineSecrets} names and never the value: a value is only looked at here, never kept. */
    static void refuseSecrets(ParsedInput input, CommandLineSecrets secrets) {
        ArgvCommandParser.optionNames(input).stream().map(option -> refusedOption(input, option, secrets)).flatMap(Optional::stream).findFirst().ifPresent(name -> {
            throw new UsageException(CliError.SECRET_ON_COMMAND_LINE, name);
        });
    }

    private static Optional<String> refusedOption(ParsedInput input, String option, CommandLineSecrets secrets) {
        return input.options().stream().filter(given -> Objects.equals(option, given.longName())).map(CommandOption::value)
                .map(value -> secrets.refused(option, value)).flatMap(Optional::stream).findFirst();
    }
}
