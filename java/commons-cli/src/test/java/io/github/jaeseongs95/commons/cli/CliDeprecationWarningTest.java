// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Deprecation;
import io.github.jaeseongs95.commons.base.Deprecations;
import io.github.jaeseongs95.commons.base.StableVersion;

/** A deprecated command or option still runs after a warning that names the release that deprecated it, the major version that removes it and its replacement. */
@VeridgerKind("UNIT")
class CliDeprecationWarningTest {

    private enum Kind {
        COMMAND, OPTION
    }

    private static final CliDeprecations<Kind> LIST = new CliDeprecations<>(new Deprecations<>(List.of(
            new Deprecation<>(Kind.COMMAND, "old-command", StableVersion.parse("15.1.0"), "new-command"),
            new Deprecation<>(Kind.OPTION, "old-command --old-flag", StableVersion.parse("15.2.0"), "--new-flag"),
            new Deprecation<>(Kind.OPTION, "other --kept", StableVersion.parse("15.2.0"), "--x"))), Kind.COMMAND, Kind.OPTION);

    @BeforeEach
    void english() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    private static List<String> run(TestPrograms.Keeping command, CliDeprecations<?> list, String... args) {
        TestPrograms.Recording output = new TestPrograms.Recording();
        new CliRunner(List.of(command), CommandLineSecrets.none(), list).run(args, TestPrograms.writing(output, TestPrograms.messages()));
        return output.warnings;
    }

    // TODO-CASE A deprecated command and its deprecated option warn, each once, and the command runs as before; an option deprecated for another command does not warn.
    @Test
    void aDeprecatedCommandAndOptionWarnAndRun() {
        TestPrograms.Keeping command = new TestPrograms.Keeping(new TestPrograms.Single("old-command"));

        List<String> warnings = run(command, LIST, "old-command", "a", "--old-flag=1", "--kept=2");

        assertThat(warnings).containsExactly(
                "warning: the command old-command is deprecated since 15.1.0 and will be removed in 16.0.0; use new-command instead.",
                "warning: the option --old-flag of the command old-command is deprecated since 15.2.0 and will be removed in 16.0.0; use --new-flag instead.");
        assertThat(command.operands).containsExactly("a");
    }

    // TODO-CASE A command that is not deprecated runs without a warning, also with an option of the same name as a deprecated one of another command.
    @Test
    void anotherCommandDoesNotWarn() {
        TestPrograms.Keeping command = new TestPrograms.Keeping(new TestPrograms.Single("other-command"));

        assertThat(run(command, LIST, "other-command", "--old-flag=1")).isEmpty();
        assertThat(command.runs).isEqualTo(1);
    }

    // TODO-CASE A program that has deprecated nothing warns of nothing.
    @Test
    void noneWarnsOfNothing() {
        TestPrograms.Keeping command = new TestPrograms.Keeping(new TestPrograms.Single("old-command"));

        assertThat(run(command, CliDeprecations.none(), "old-command", "--old-flag=1")).isEmpty();
        assertThat(command.runs).isEqualTo(1);
    }
}
