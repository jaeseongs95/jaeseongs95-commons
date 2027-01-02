// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.Comparator;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The machinery of a command line in a program with an application context; {@link StandaloneCommand} makes it without one. The program gives a bean of each of
 * {@link CommandLineSecrets}, {@link CliDeprecations} and {@link ArgumentPhrases} ({@code none()} where it has nothing of the kind) and its commands as beans of
 * {@link ShellCommand}.
 */
@Configuration(proxyBeanMethods = false)
public class CommandLineConfiguration {

    /** Creates the configuration, which the context does. */
    public CommandLineConfiguration() {
    }

    /** The messages in the language of the process and its thread. */
    @Bean
    CliMessages cliMessages(MessageSource messageSource, ArgumentPhrases phrases) {
        return new CliMessages(messageSource, null, phrases);
    }

    /** The commands are not asked for here, but when a usage text is made (see {@link CliErrorTranslator}). */
    @Bean
    CliErrorTranslator cliErrorTranslator(CliMessages messages, ObjectProvider<ShellCommand> available) {
        return new CliErrorTranslator(messages, () -> inOrder(available));
    }

    @Bean
    CliExitCodeMapper cliExitCodeMapper(CliErrorTranslator translator) {
        return new CliExitCodeMapper(translator);
    }

    @Bean
    CliRunner cliRunner(List<ShellCommand> available, CommandLineSecrets secrets, CliDeprecations<?> deprecations) {
        return new CliRunner(available, secrets, deprecations);
    }

    @Bean
    StandardInput standardInput() {
        return new StandardInput();
    }

    @Bean
    CliOutput cliOutput() {
        return new StreamCliOutput();
    }

    /** The names of the commands of the program, in the order of their enum (the order of the usage text). */
    private static List<CommandName> inOrder(ObjectProvider<ShellCommand> available) {
        return available.orderedStream().map(ShellCommand::name)
                .sorted(Comparator.comparingInt((CommandName name) -> name instanceof Enum<?> constant ? constant.ordinal() : 0))
                .toList();
    }
}
