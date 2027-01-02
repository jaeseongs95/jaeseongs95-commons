// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CliRunnerTest {

    /** The option {@code password} is a secret, and so is any value that holds the word. */
    private static final CommandLineSecrets SECRETS = (option, value) -> "password".equals(option) ? Optional.of("the password")
            : Optional.ofNullable(value).filter(text -> text.contains("hidden")).map(_ -> option);

    private final TestPrograms.Keeping keep = new TestPrograms.Keeping(TestPrograms.Name.KEEP);
    private final TestPrograms.Keeping other = new TestPrograms.Keeping(TestPrograms.Name.OTHER);
    private final CliRunner runner = new CliRunner(List.of(keep, other), SECRETS, CliDeprecations.none());

    private void assertRefused(ThrowingCallable line, ErrorKey code, String... arguments) {
        assertThatThrownBy(line).isInstanceOfSatisfying(UsageException.class, refusal -> {
            assertThat(refusal.code()).isEqualTo(code);
            assertThat(refusal.arguments()).containsExactly(arguments);
        });
        assertThat(keep.runs).isZero();
    }

    private ThrowingCallable run(String... words) {
        return () -> runner.run(words, TestPrograms.silent());
    }

    // TODO-CASE A secret on the line, by its name or by a value that holds one, is refused before any command runs, and the refusal holds no value.
    @Test
    void aSecretIsRefusedBeforeAnyCommandRuns() {
        assertRefused(run("keep", "--password=x"), CliError.SECRET_ON_COMMAND_LINE, "the password");
        assertRefused(run("keep", "--password"), CliError.SECRET_ON_COMMAND_LINE, "the password");
        assertRefused(run("keep", "--note=a", "--note=a hidden one"), CliError.SECRET_ON_COMMAND_LINE, "note");
        assertRefused(run("--password=x"), CliError.SECRET_ON_COMMAND_LINE, "the password");
    }

    // TODO-CASE A line without a command, with an unknown one, with an undeclared option or an option without a name is refused.
    @Test
    void aWrongLineIsRefused() {
        assertRefused(run(), CliError.MISSING_COMMAND);
        assertRefused(run("none"), CliError.UNKNOWN_COMMAND);
        assertRefused(run("keep", "--nope=1"), CliError.UNKNOWN_OPTION);
        assertRefused(run("keep", "--=1"), CliError.UNKNOWN_OPTION);
    }

    // TODO-CASE Spring properties, the flags of Boot and words after the end of the options pass.
    @Test
    void propertiesAndBootFlagsPass() throws Throwable {
        run("keep", "--a.property=1", "--debug", "--trace", "--", "--not-an-option").call();

        assertThat(keep.operands).containsExactly("--not-an-option");
    }

    // TODO-CASE A program whose enum names a command without a bean does not start.
    @Test
    void everyNamedCommandNeedsItsBean() {
        assertThatThrownBy(() -> new CliRunner(List.of(keep), SECRETS, CliDeprecations.none())).isInstanceOf(IllegalStateException.class).hasMessageContaining("OTHER");
    }
}
