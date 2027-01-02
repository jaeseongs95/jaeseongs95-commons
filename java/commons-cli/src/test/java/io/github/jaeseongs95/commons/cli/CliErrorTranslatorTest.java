// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.i18n.LocaleContextHolder;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The failure analyzer asks for the translator after a failed start, possibly while a bean is still being made. The translator must not need any command bean for a refusal that is no
 * usage error, or that start would fail a second time and the user would see a stack trace.
 */
@VeridgerKind("UNIT")
class CliErrorTranslatorTest {

    private enum Reason implements ErrorKey {
        TEST_FILE_INVALID;

        @Override
        public String messageKey() {
            return "error.TEST_FILE_INVALID";
        }
    }

    @BeforeEach
    void english() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    /** The commands are looked up only when a usage text is made: asking before is counted and fails. */
    private static final class Commands implements ObjectProvider<ShellCommand> {

        private final @Nullable ShellCommand only;
        int asked;

        Commands(@Nullable ShellCommand only) {
            this.only = only;
        }

        private ShellCommand command() {
            asked++;
            if (only == null) {
                throw new IllegalStateException("the commands were asked for");
            }
            return only;
        }

        @Override
        public ShellCommand getObject(@Nullable Object... args) {
            return command();
        }

        @Override
        public ShellCommand getObject() {
            return command();
        }

        @Override
        public ShellCommand getIfAvailable() {
            return command();
        }

        @Override
        public ShellCommand getIfUnique() {
            return command();
        }

        @Override
        public Stream<ShellCommand> stream() {
            return Stream.of(command());
        }

        @Override
        public Stream<ShellCommand> orderedStream() {
            return Stream.of(command());
        }
    }

    // TODO-CASE The translator is made, and a refusal that is no usage error is translated, without asking for any command bean.
    @Test
    void aFailureIsTranslatedWithoutTheCommandBeans() {
        Commands commands = new Commands(null);
        CliErrorTranslator translator = new CommandLineConfiguration().cliErrorTranslator(TestPrograms.messages(), commands);

        CliErrorTranslator.Report report = translator.translate(new FailureException(CliError.IO_FAILED, "a.txt", "denied"));

        assertThat(report.status()).isEqualTo(ExitStatus.FAILURE);
        assertThat(report.description()).contains("a.txt", "denied");
        assertThat(report.action()).isNull();
        assertThat(commands.asked).isZero();
    }

    // TODO-CASE The usage text of a refused command line is made from the commands that run, the header of their program first.
    @Test
    void aUsageErrorListsTheCommandsThatRun() {
        Commands commands = new Commands(new TestPrograms.Keeping(new TestPrograms.Single("tests-migrate")));

        CliErrorTranslator.Report report = new CommandLineConfiguration().cliErrorTranslator(TestPrograms.messages(), commands)
                .translate(new UsageException(CliError.MISSING_COMMAND));

        assertThat(report.status()).isEqualTo(ExitStatus.USAGE);
        assertThat(Objects.requireNonNull(report.action()).lines().toList()).hasSize(2);
        assertThat(report.action()).startsWith("Usage: java -jar program.jar").contains("tests-migrate");
    }

    // TODO-CASE A refusal of a command shows the words that the program put into it in the language of the reader, and keeps a path as it is.
    @Test
    void theWordsOfAnArgumentAreInTheLanguageOfTheReader() {
        ArgumentPhrases phrases = (code, argument, locale) -> "TEST_FILE_INVALID".equals(code) && "it is not a JSON object".equals(argument)
                && Locale.KOREAN.getLanguage().equals(locale.getLanguage()) ? "JSON 객체가 아님" : argument;
        CliErrorTranslator translator = new CommandLineConfiguration()
                .cliErrorTranslator(CliMessages.of(TestPrograms.BASENAMES, phrases).in(Locale.KOREAN), new Commands(null));

        CliErrorTranslator.Report report = translator.translate(new FailureException(Reason.TEST_FILE_INVALID, "plan.json", "it is not a JSON object"));

        assertThat(report.description()).contains("plan.json", "JSON 객체가 아님").doesNotContain("it is not");
    }

    // TODO-CASE A missing operator step ends with its own exit status, and the exit code of Boot is found anywhere in the causes.
    @Test
    void theExitCodeFollowsTheKindOfRefusal() {
        CliErrorTranslator translator = CliErrorTranslator.withoutContext(TestPrograms.messages(), List.of(TestPrograms.Name.values()));
        CliExitCodeMapper mapper = new CliExitCodeMapper(translator);

        assertThat(translator.translate(new OperatorStepException(CliError.IO_FAILED, "a", "b")).status()).isEqualTo(ExitStatus.OPERATOR_STEP);
        assertThat(mapper.getExitCode(new IllegalStateException(new OperatorStepException(CliError.IO_FAILED, "a", "b")))).isEqualTo(3);
        assertThat(mapper.getExitCode(new FailureException(CliError.IO_FAILED, "a", "b"))).isEqualTo(1);
        assertThat(mapper.getExitCode(new UsageException(CliError.UNKNOWN_COMMAND))).isEqualTo(2);
        assertThat(mapper.getExitCode(new IllegalStateException("not a refusal"))).isZero();
    }
}
