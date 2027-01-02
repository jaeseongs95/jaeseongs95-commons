// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.shell.core.command.CommandContext;

/** The commands, outputs and texts the tests of this module share. */
final class TestPrograms {

    static final List<String> BASENAMES = List.of("io/github/jaeseongs95/commons/cli/test-messages");

    private TestPrograms() {
    }

    /** The commands of a program whose usage text lists them in this order. */
    enum Name implements CommandName {
        KEEP("keep", "usage.keep"), OTHER("other", "usage.other");

        private final String word;
        private final String usageKey;

        Name(String word, String usageKey) {
            this.word = word;
            this.usageKey = usageKey;
        }

        @Override
        public String cliName() {
            return word;
        }

        @Override
        public String usageKey() {
            return usageKey;
        }
    }

    /** A name of a program of its own, so the runner asks for no other command. */
    record Single(String cliName) implements CommandName {

        @Override
        public String usageKey() {
            return "usage.tests-migrate";
        }
    }

    /** A command that keeps what reaches it. */
    static final class Keeping implements ShellCommand {

        final List<String> operands = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        int runs;
        @Nullable RuntimeException refusal;
        private final CommandName name;

        Keeping(CommandName name) {
            this.name = name;
        }

        @Override
        public CommandName name() {
            return name;
        }

        @Override
        public Set<String> options() {
            return Set.of("note", "old-flag", "kept");
        }

        @Override
        public void run(CommandContext context, CommandCall call) {
            runs++;
            if (refusal != null) {
                throw refusal;
            }
            operands.addAll(CliOptions.operands(context));
            List<String> given = CliOptions.values(context, "note");
            if (given != null) {
                notes.addAll(given);
            }
        }
    }

    /** What the program says. */
    static final class Recording implements CliOutput {

        final List<String> infos = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        @Override
        public void info(String text) {
            infos.add(text);
        }

        @Override
        public void warn(String text) {
            warnings.add(text);
        }
    }

    static CliMessages messages() {
        return CliMessages.of(BASENAMES, ArgumentPhrases.none());
    }

    static CommandCall writing(CliOutput output, CliMessages messages) {
        return CommandCall.ofThisProcess(new StandardEnvironment(), InputStream.nullInputStream(), output, messages);
    }

    static CommandCall silent() {
        return writing(new Recording(), messages());
    }
}
