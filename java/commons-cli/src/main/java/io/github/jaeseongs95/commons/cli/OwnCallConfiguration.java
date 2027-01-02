// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.shell.core.ShellRunner;

/** The call of a program that runs its command itself: what the command takes comes from the process of the program. It needs {@link CommandLineConfiguration}. */
@Configuration(proxyBeanMethods = false)
public class OwnCallConfiguration {

    /** Creates the configuration, which the context does. */
    public OwnCallConfiguration() {
    }

    @Bean
    CommandCall ownCall(ConfigurableEnvironment settings, StandardInput input, CliOutput output, CliMessages messages) {
        return CommandCall.ofThisProcess(settings, input.stream(), output, messages);
    }

    /** The runner of Spring Shell for the command line of the program, which keeps the words as the program got them. */
    @Bean
    ShellRunner ownShell(CliRunner runner, CommandCall ownCall) {
        return words -> runner.run(words, ownCall);
    }

    /** Boot runs it when the program has started. */
    @Bean
    ApplicationRunner ownCommand(ShellRunner ownShell) {
        return arguments -> ownShell.run(arguments.getSourceArgs());
    }
}
