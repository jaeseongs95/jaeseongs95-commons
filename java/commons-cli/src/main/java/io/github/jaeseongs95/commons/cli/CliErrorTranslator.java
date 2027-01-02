// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.function.Supplier;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/** The one place where a refused command becomes an exit status and its texts. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class CliErrorTranslator {

    /**
     * A refusal as a person reads it.
     *
     * @param status how the program ends
     * @param description why it was refused
     * @param action what to do next (the usage text for a usage error), or {@code null}
     */
    public record Report(ExitStatus status, String description, @Nullable String action) {
    }

    private final CliMessages messages;
    /**
     * The names of the commands of the program in the order of the usage text, asked for only when a usage text is made. The failure analyzer asks for this class after a failed
     * start, possibly while a bean is still being made; the commands are beans that may need the very bean that failed, so asking for them at construction would fail the report a
     * second time. A usage error is thrown by the runner, when every bean exists.
     */
    private final Supplier<List<CommandName>> commands;

    /** The translator of a program that reports before it has a context, or without one. */
    static CliErrorTranslator withoutContext(CliMessages messages, List<? extends CommandName> commands) {
        return new CliErrorTranslator(messages, () -> List.copyOf(commands));
    }

    /**
     * The report of a refusal.
     *
     * @param exception the refusal
     * @return the report
     */
    public Report translate(CliException exception) {
        String description = messages.get(exception.code().messageKey(),
                exception.arguments().stream().map(argument -> messages.argument(exception.code().name(), argument)).toArray(String[]::new));
        return switch (exception) {
            case UsageException usage -> new Report(ExitStatus.USAGE, description, usageText(usage));
            case FailureException _ -> new Report(ExitStatus.FAILURE, description, null);
            case OperatorStepException _ -> new Report(ExitStatus.OPERATOR_STEP, description, null);
        };
    }

    /** The usage line of the refused command, or of every command when there is none (no word or a word that is no command). */
    private String usageText(UsageException usage) {
        List<CommandName> shown = usage.command().map(List::of).orElseGet(commands);
        return CliHelp.usageText(messages::get, shown);
    }
}
