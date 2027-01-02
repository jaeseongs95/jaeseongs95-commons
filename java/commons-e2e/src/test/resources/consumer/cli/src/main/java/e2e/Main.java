// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.shell.core.command.CommandContext;

import io.github.jaeseongs95.commons.cli.ArgumentPhrases;
import io.github.jaeseongs95.commons.cli.CliDeprecations;
import io.github.jaeseongs95.commons.cli.CliOptions;
import io.github.jaeseongs95.commons.cli.CliOutput;
import io.github.jaeseongs95.commons.cli.CliRules;
import io.github.jaeseongs95.commons.cli.CommandCall;
import io.github.jaeseongs95.commons.cli.CommandName;
import io.github.jaeseongs95.commons.cli.ShellCommand;
import io.github.jaeseongs95.commons.cli.StandaloneCommand;

/** A program of one command, run without an application context: a good line, and a line with a secret on it. */
public final class Main {
    private static final List<String> BASENAMES = List.of("e2e/messages");

    private Main() {
    }

    private enum Name implements CommandName {
        GREET;

        @Override
        public String cliName() {
            return "greet";
        }

        @Override
        public String usageKey() {
            return "usage.greet";
        }
    }

    public static void main(String[] args) {
        List<String> warnings = new ArrayList<>();
        CliOutput output = new CliOutput() {
            @Override
            public void info(String text) {
                System.out.println(text);
            }

            @Override
            public void warn(String text) {
                warnings.add(text);
            }
        };
        ShellCommand greet = new ShellCommand() {
            @Override
            public CommandName name() {
                return Name.GREET;
            }

            @Override
            public void run(CommandContext context, CommandCall call) {
                System.out.println("e2e.cli.operands=" + CliOptions.operands(context));
            }
        };
        CliRules rules = new CliRules((option, _) -> "password".equals(option) ? Optional.of(option) : Optional.empty(), CliDeprecations.none(),
                ArgumentPhrases.none());

        System.out.println("e2e.cli.exit=" + StandaloneCommand.run(greet, new String[] {"greet", "world"}, BASENAMES, output, rules));
        System.out.println("e2e.cli.refused=" + StandaloneCommand.run(greet, new String[] {"greet", "--password=hidden-value"}, BASENAMES, output, rules));
        System.out.println("e2e.cli.warned=" + !warnings.isEmpty());
        System.out.println("e2e.cli.leaked=" + warnings.stream().anyMatch(text -> text.contains("hidden-value")));
    }
}
