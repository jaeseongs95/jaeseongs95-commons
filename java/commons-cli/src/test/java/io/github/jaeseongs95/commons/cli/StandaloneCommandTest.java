// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class StandaloneCommandTest {

    private static final CliRules RULES = new CliRules((option, _) -> "password".equals(option) ? Optional.of(option) : Optional.empty(), CliDeprecations.none(),
            ArgumentPhrases.none());
    private static final CliHelp.Program PROGRAM = new CliHelp.Program("program", null, List.of(TestPrograms.Name.values()), TestPrograms.BASENAMES);

    private final TestPrograms.Recording output = new TestPrograms.Recording();

    @BeforeEach
    void english() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    // TODO-CASE A command without a context runs with the words of the line and ends with success.
    @Test
    void aCommandRuns() {
        TestPrograms.Keeping keep = new TestPrograms.Keeping(TestPrograms.Name.KEEP);

        assertThat(StandaloneCommand.run(keep, new String[] {"keep", "a"}, TestPrograms.BASENAMES, output, RULES)).isZero();
        assertThat(keep.operands).containsExactly("a");
        assertThat(output.warnings).isEmpty();
    }

    // TODO-CASE A refusal of a command without a context is written with the usage line of that command and gives its exit code.
    @Test
    void aRefusalIsReported() {
        TestPrograms.Keeping keep = new TestPrograms.Keeping(TestPrograms.Name.KEEP);

        assertThat(StandaloneCommand.run(keep, new String[] {"keep", "--nope"}, TestPrograms.BASENAMES, output, RULES)).isEqualTo(2);
        assertThat(output.warnings).hasSize(2);
        assertThat(output.warnings.getLast()).isEqualTo("Usage: java -jar program.jar <command>\nkeep [--note=<text>]");
        assertThat(keep.runs).isZero();
    }

    // TODO-CASE A line that names no command of the program lists every command, and a secret on it is refused first.
    @Test
    void anUnknownWordListsEveryCommand() {
        assertThat(StandaloneCommand.refuse(PROGRAM, new String[] {"none"}, output, RULES)).isEqualTo(2);
        assertThat(output.warnings).containsExactly("This program has no such command.",
                "Usage: java -jar program.jar <command>\nkeep [--note=<text>]\nother <path>");

        output.warnings.clear();
        assertThat(StandaloneCommand.refuse(PROGRAM, new String[] {"none", "--password=x"}, output, RULES)).isEqualTo(2);
        assertThat(output.warnings.getFirst()).contains("password").doesNotContain("=x");
    }

    // TODO-CASE Looking for secrets alone ends with success and says nothing when the line has none.
    @Test
    void aLineWithoutASecretPasses() {
        assertThat(StandaloneCommand.refuseSecrets(PROGRAM, new String[] {"keep"}, output, RULES)).isZero();
        assertThat(output.warnings).isEmpty();
        assertThat(StandaloneCommand.refuseSecrets(PROGRAM, new String[] {"keep", "--password=x"}, output, RULES)).isEqualTo(2);
    }
}
