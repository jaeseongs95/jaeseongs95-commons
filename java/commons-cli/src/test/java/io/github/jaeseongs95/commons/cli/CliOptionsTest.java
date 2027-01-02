// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.Writer;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.shell.core.InputReader;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.CommandRegistry;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CliOptionsTest {

    private static CommandContext context(String... words) {
        CommandRegistry registry = new CallRegistry(new TestPrograms.Keeping(new TestPrograms.Single("read")), TestPrograms.silent());
        return new CommandContext(new ArgvCommandParser(registry, words).parse(""), registry, new PrintWriter(Writer.nullWriter()), new InputReader() {
        });
    }

    private static void assertRefused(ThrowingCallable read, ErrorKey code) {
        assertThatThrownBy(read).isInstanceOfSatisfying(UsageException.class, refusal -> assertThat(refusal.code()).isEqualTo(code));
    }

    // TODO-CASE An absent option, one without a value, one with a value and one given twice are told apart.
    @Test
    void theValueOfAnOption() {
        CommandContext line = context("read", "--a=1", "--b", "--c=", "--d=1", "--d=2");

        assertThat(CliOptions.value(line, "a")).contains("1");
        assertThat(CliOptions.value(line, "none")).isEmpty();
        assertThat(CliOptions.values(line, "b")).isEmpty();
        assertThat(CliOptions.given(line, "b")).isTrue();
        assertThat(CliOptions.names(line)).containsExactly("a", "b", "c", "d");
        assertRefused(() -> CliOptions.value(line, "b"), CliError.MISSING_OPTION_VALUE);
        assertRefused(() -> CliOptions.value(line, "c"), CliError.MISSING_OPTION_VALUE);
        assertRefused(() -> CliOptions.value(line, "d"), CliError.TOO_MANY_ARGUMENTS);
        assertRefused(() -> CliOptions.required(line, "none"), CliError.MISSING_ARGUMENT);
    }

    // TODO-CASE A whole number is read with white space around it, and a flag has no value.
    @Test
    void numbersAndFlags() {
        CommandContext line = context("read", "--n= 7 ", "--x=seven", "--f", "--g=1");

        assertThat(CliOptions.integerOrNull(line, "n")).isEqualTo(7);
        assertThat(CliOptions.integerOrNull(line, "none")).isNull();
        assertThat(CliOptions.flag(line, "f")).isTrue();
        assertThat(CliOptions.flag(line, "none")).isFalse();
        assertRefused(() -> CliOptions.integerOrNull(line, "x"), CliError.INVALID_OPTION_VALUE);
        assertRefused(() -> CliOptions.flag(line, "g"), CliError.INVALID_OPTION_VALUE);
    }

    // TODO-CASE The one operand of a command is required and no second one is taken.
    @Test
    void theOnlyOperand() {
        assertThat(CliOptions.onlyOperand(CliOptions.operands(context("read", "a")))).isEqualTo("a");
        assertRefused(() -> CliOptions.onlyOperand(CliOptions.operands(context("read"))), CliError.MISSING_ARGUMENT);
        assertRefused(() -> CliOptions.onlyOperand(CliOptions.operands(context("read", "a", "b"))), CliError.TOO_MANY_ARGUMENTS);
    }
}
