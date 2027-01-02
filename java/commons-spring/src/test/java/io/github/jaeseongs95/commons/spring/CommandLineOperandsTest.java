// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.veridger.adapter.junit5.VeridgerKind;

/** The operands of a command line, as text. */
@VeridgerKind("UNIT")
class CommandLineOperandsTest {

    private static StandardEnvironment commandLine(String... args) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new SimpleCommandLinePropertySource(args));
        return environment;
    }

    // TODO-CASE the operands are read as they were given, a placeholder in them is text, and the first one is the command
    @Test
    void operandsAreNotResolved() {
        StandardEnvironment environment = commandLine("code-set", "--quiet", "say ${x}");

        assertThat(CommandLineOperands.raw(environment)).isEqualTo("code-set,say ${x}");
        assertThat(CommandLineOperands.first(environment)).isEqualTo("code-set");
        assertThat(CommandLineOperands.first(commandLine("migrate"))).isEqualTo("migrate");
    }

    // TODO-CASE a command line without operands gives an empty text
    @Test
    void noOperandGivesAnEmptyText() {
        assertThat(CommandLineOperands.raw(commandLine("--quiet"))).isEmpty();
        assertThat(CommandLineOperands.first(new StandardEnvironment())).isEmpty();
    }
}
