// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CliHelpTest {

    private static final CliHelp.Program PROGRAM = new CliHelp.Program("program", "1.2.3", List.of(TestPrograms.Name.values()), TestPrograms.BASENAMES);
    private static final String HEADER = "Usage: java -jar program.jar <command>";

    private final List<String> said = new ArrayList<>();

    @BeforeEach
    void english() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    // TODO-CASE A help word in front lists every command, and --help after a command shows its line alone.
    @Test
    void helpShowsTheCommands() {
        for (String word : List.of("--help", "-h", "help")) {
            assertThat(CliHelp.answer(new String[] {word}, PROGRAM, said::add)).isTrue();
        }
        assertThat(said).hasSize(3).containsOnly(HEADER + "\nkeep [--note=<text>]\nother <path>");

        said.clear();
        assertThat(CliHelp.answer(new String[] {"other", "--help"}, PROGRAM, said::add)).isTrue();
        assertThat(said).containsExactly(HEADER + "\nother <path>");
    }

    // TODO-CASE --version alone names the program and its version, and says so when the version is unknown.
    @Test
    void theVersionIsTold() {
        assertThat(CliHelp.answer(new String[] {"--version"}, PROGRAM, said::add)).isTrue();
        CliHelp.answer(new String[] {"--version"}, new CliHelp.Program("program", null, List.of(), TestPrograms.BASENAMES), said::add);

        assertThat(said).containsExactly("program 1.2.3", "program (version unknown: not started from its release jar)");
    }

    // TODO-CASE Any other line is no request for help, also --help after an unknown word or after the end of the options.
    @Test
    void otherLinesAreNotAnswered() {
        for (String[] line : new String[][] {{}, {"keep"}, {"none", "--help"}, {"keep", "--", "--help"}, {"--version", "keep"}}) {
            assertThat(CliHelp.answer(line, PROGRAM, said::add)).as("%s", List.of(line)).isFalse();
        }
        assertThat(said).isEmpty();
    }

    // TODO-CASE The text of no command is the header alone, and a program keeps its own copies of the lists it was made with.
    @Test
    void theTextWithoutACommandAndTheCopies() {
        assertThat(CliHelp.usageText(key -> "<" + key + ">", List.of())).isEqualTo("<usage.header>");

        List<CommandName> commands = new ArrayList<>(List.of(TestPrograms.Name.KEEP));
        List<String> basenames = new ArrayList<>(TestPrograms.BASENAMES);
        CliHelp.Program program = new CliHelp.Program("program", null, commands, basenames);
        commands.clear();
        basenames.clear();

        assertThat(program.commands()).isEqualTo(List.of(TestPrograms.Name.KEEP));
        assertThat(program.basenames()).isEqualTo(TestPrograms.BASENAMES);
    }
}
