// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.CommandOption;

/**
 * Reads the operands and the options of a command from its {@link CommandContext}. The options have the form that Spring Boot's own parser understands, {@code --name=value}
 * (<a href="https://docs.spring.io/spring-boot/reference/features/external-config.html">Spring Boot external config</a>). A value is never written as a second word, because Boot
 * reads that as a non-option argument. The runner has already refused every option a command does not declare.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CliOptions {

    /**
     * The words after the command name.
     *
     * @param context the context of the command
     * @return the words
     */
    public static List<String> operands(CommandContext context) {
        return context.parsedInput().arguments().stream().<String>map(argument -> Objects.requireNonNull(argument.value())).toList();
    }

    /**
     * The names of the options that the line gives.
     *
     * @param context the context of the command
     * @return the names
     */
    public static Set<String> names(CommandContext context) {
        return ArgvCommandParser.optionNames(context.parsedInput());
    }

    /**
     * Whether the line gives an option, with a value or without.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return whether it does
     */
    public static boolean given(CommandContext context, String name) {
        return named(context, name).findAny().isPresent();
    }

    /**
     * Every value of {@code --name=<value>}.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return {@code null} when the option is absent, empty when it is given without a value
     */
    public static @Nullable List<String> values(CommandContext context, String name) {
        return given(context, name) ? named(context, name).flatMap(option -> Stream.ofNullable(option.value())).toList() : null;
    }

    private static Stream<CommandOption> named(CommandContext context, String name) {
        return context.parsedInput().options().stream().filter(option -> Objects.equals(option.longName(), name));
    }

    /**
     * The operand of a command that takes exactly one.
     *
     * @param operands the operands
     * @return the one
     * @throws UsageException MISSING_ARGUMENT for none, TOO_MANY_ARGUMENTS for more than one
     */
    public static String onlyOperand(List<String> operands) {
        if (operands.isEmpty()) {
            throw new UsageException(CliError.MISSING_ARGUMENT);
        }
        if (operands.size() > 1) {
            throw new UsageException(CliError.TOO_MANY_ARGUMENTS);
        }
        return operands.getFirst();
    }

    /**
     * The value of {@code --name=<value>}.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return the value, empty when the option is absent
     * @throws UsageException MISSING_OPTION_VALUE for {@code --name} or {@code --name=} (no value), TOO_MANY_ARGUMENTS for the option given twice
     */
    public static Optional<String> value(CommandContext context, String name) {
        return Optional.ofNullable(valueOrNull(context, name));
    }

    /**
     * As {@link #value}, but an absent option is {@code null}, for a caller whose own records say "not given" with a {@code null} component.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return the value or {@code null}
     * @throws UsageException MISSING_OPTION_VALUE for {@code --name} or {@code --name=} (no value), TOO_MANY_ARGUMENTS for the option given twice
     */
    public static @Nullable String valueOrNull(CommandContext context, String name) {
        List<String> values = values(context, name);
        if (values == null) {
            return null;
        }
        if (values.size() > 1) {
            throw new UsageException(CliError.TOO_MANY_ARGUMENTS);
        }
        if (values.isEmpty() || values.getFirst().isBlank()) {
            throw new UsageException(CliError.MISSING_OPTION_VALUE);
        }
        return values.getFirst();
    }

    /**
     * As {@link #valueOrNull}, for a whole number (white space around it is allowed).
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return the number or {@code null}
     * @throws UsageException INVALID_OPTION_VALUE when the value is not a number (the {@link NumberFormatException} is the cause; the message names no value)
     */
    public static @Nullable Integer integerOrNull(CommandContext context, String name) {
        String text = valueOrNull(context, name);
        if (text == null) {
            return null;
        }
        try {
            return Integer.valueOf(text.strip());
        } catch (NumberFormatException notANumber) {
            throw new UsageException(CliError.INVALID_OPTION_VALUE, notANumber);
        }
    }

    /**
     * As {@link #value}, but the option is required.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return the value
     * @throws UsageException MISSING_ARGUMENT when it is absent
     */
    public static String required(CommandContext context, String name) {
        return value(context, name).orElseThrow(() -> new UsageException(CliError.MISSING_ARGUMENT));
    }

    /**
     * Whether a flag is given; a flag has no value.
     *
     * @param context the context of the command
     * @param name the name without the dashes
     * @return whether it is
     * @throws UsageException INVALID_OPTION_VALUE for {@code --name=<value>}
     */
    public static boolean flag(CommandContext context, String name) {
        List<String> values = values(context, name);
        if (values == null) {
            return false;
        }
        if (!values.isEmpty()) {
            throw new UsageException(CliError.INVALID_OPTION_VALUE);
        }
        return true;
    }
}
