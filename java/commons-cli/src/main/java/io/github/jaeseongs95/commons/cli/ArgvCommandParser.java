// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;

import org.springframework.shell.core.command.CommandOption;
import org.springframework.shell.core.command.CommandRegistry;
import org.springframework.shell.core.command.DefaultCommandParser;
import org.springframework.shell.core.command.ParsedInput;

import io.github.jaeseongs95.commons.base.CommandWords;

/**
 * Spring Shell's parser for the words of a command line as the program got them. It holds the words itself and never puts them together into one text to take apart again, and each
 * value is quoted for the parser, so it comes back exactly as it was given, with whatever characters it holds.
 *
 * <p>The grammar is Spring Boot's: an option is a word that begins with {@code --} and holds its value after {@code =}, never in the next word; {@code --} ends the options; every
 * other word, a single dash included, is an operand, and the first operand names the command, also when options stand before it. Spring Shell reads each of these forms otherwise, so
 * the words are put into its own form for it.
 *
 * <p>Making a parser keeps the logger of Spring Shell that writes the line, values included, quiet.
 */
public final class ArgvCommandParser extends DefaultCommandParser {

    private static final String OPTION = "--";
    private final String[] words;

    /**
     * A parser of one line.
     *
     * @param commands the commands
     * @param words the words of the line
     */
    public ArgvCommandParser(CommandRegistry commands, String... words) {
        super(commands);
        this.words = words.clone();
        ShellLogFilter.install();
    }

    /**
     * What these words say, for a look at them before a command runs.
     *
     * @param words the words of the line
     * @return what they say
     * @throws UsageException UNKNOWN_OPTION for an option without a name
     */
    public static ParsedInput read(String... words) {
        return new ArgvCommandParser(new CommandRegistry(), words).parse("");
    }

    /**
     * The word that names the command.
     *
     * @param words the words of the line
     * @return the first operand, if there is one
     */
    public static Optional<String> commandWord(String... words) {
        return CommandWords.operands(words).stream().findFirst();
    }

    /**
     * Whether a word is an option without a name, as {@code --=value}: Spring Boot refuses it with the word in its message.
     *
     * @param words the words of the line
     * @return whether there is one
     */
    public static boolean hasUnnamedOption(String... words) {
        return CommandWords.beforeEndOfOptions(words).stream().anyMatch(word -> word.startsWith(OPTION + "="));
    }

    /**
     * The names of the options that the line gives, each once.
     *
     * @param input what the parser read
     * @return the names in their natural order
     */
    public static SortedSet<String> optionNames(ParsedInput input) {
        SortedSet<String> names = new TreeSet<>();
        input.options().forEach(option -> names.add(Objects.requireNonNull(option.longName())));
        return names;
    }

    @Override
    public ParsedInput parse(String input) {
        ParsedInput parsed = super.parse(input);
        ParsedInput.Builder result = ParsedInput.builder().commandName(parsed.commandName());
        // an option without "=" has no value, which is not the same as an empty one; Spring Shell keeps the order of the options
        List<String> given = CommandWords.beforeEndOfOptions(words).stream().filter(word -> word.startsWith(OPTION)).toList();
        for (int index = 0; index < given.size(); index++) {
            CommandOption option = parsed.options().get(index);
            result.addOption(given.get(index).indexOf('=') < 0 ? CommandOption.with().longName(Objects.requireNonNull(option.longName())).build() : option);
        }
        parsed.arguments().forEach(result::addArgument);
        return result.build();
    }

    /** The words that the parser holds, whatever the input is: the command first, then the options and operands, in the form in which Spring Shell reads each as what it is. */
    @Override
    protected List<String> tokenize(String input) {
        if (hasUnnamedOption(words)) {
            throw new UsageException(CliError.UNKNOWN_OPTION);
        }
        List<String> tokens = new ArrayList<>();
        String command = null;
        boolean optionsEnded = false;
        for (String word : words) {
            if (!optionsEnded && OPTION.equals(word)) {
                optionsEnded = true;
            } else if (!optionsEnded && word.startsWith(OPTION)) {
                int equals = word.indexOf('=');
                tokens.add(equals < 0 ? word + "=" : word.substring(0, equals + 1) + quote(word.substring(equals + 1)));
            } else if (command == null) {
                command = word;
            } else {
                tokens.add(quote(word));
            }
        }
        // the name of a command is the one word that the parser takes as it is
        tokens.addFirst(Objects.requireNonNullElse(command, ""));
        return tokens;
    }

    private static String quote(String word) {
        return '"' + word.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
