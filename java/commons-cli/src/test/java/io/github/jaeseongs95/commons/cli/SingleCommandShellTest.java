// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.LoggerFactory;
import org.springframework.shell.core.command.DefaultCommandParser;
import org.veridger.adapter.junit5.VeridgerKind;

/** A command line that Spring Shell parses and runs: what reaches the command, what comes back and what is logged. */
@VeridgerKind("UNIT")
@Isolated("raises the levels of the loggers of the JVM")
class SingleCommandShellTest {

    /** What a shell that joins or splits a line, or unquotes a value, would change. */
    private static final List<String> HARD_WORDS = List.of("two  blanks", " around ", "C:\\new folder\\", "\\\\host\\share", "\"quoted\"", "'quoted'", "\\\"", "it's",
            "say \"hi\"", "a=b=--c", "", "-h", "-x", "@file", "line\nbreak\ttab", "\0");

    private static TestPrograms.Keeping keep() {
        return new TestPrograms.Keeping(new TestPrograms.Single("keep"));
    }

    private static void run(TestPrograms.Keeping command, String... words) {
        new CliRunner(List.of(command), CommandLineSecrets.none(), CliDeprecations.none()).run(words, TestPrograms.silent());
    }

    // TODO-CASE An operand and an option value reach the command exactly as the program got them.
    @Test
    void everyWordReachesTheCommandAsItWasGiven() {
        for (String word : HARD_WORDS) {
            TestPrograms.Keeping command = keep();

            run(command, "keep", word, "--note=" + word);

            assertThat(command.operands).containsExactly(word);
            assertThat(command.notes).containsExactly(word);
        }
    }

    // TODO-CASE A word with a null character, which another process can send, reaches the command as it was given.
    @Test
    void aWordWithANullCharacterStaysOne() {
        TestPrograms.Keeping command = keep();
        String word = "before\0--note=after";

        run(command, "keep", word, "--note=" + word);

        assertThat(command.operands).containsExactly(word);
        assertThat(command.notes).containsExactly(word);
    }

    // TODO-CASE What a command throws comes back as it was thrown, so that it keeps its exit code.
    @Test
    void theFailureOfACommandIsNotWrapped() {
        TestPrograms.Keeping command = keep();
        command.refusal = new IllegalStateException("the command fails");

        assertThatThrownBy(() -> run(command, "keep")).isSameAs(command.refusal);
    }

    // TODO-CASE No logger writes a value of the command line, also when the user turns every logger up by its name.
    @Test
    void noLoggerWritesAValueOfTheLine() {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        List<Logger> raised = List.of(root, (Logger) LoggerFactory.getLogger(DefaultCommandParser.class));
        List<Level> before = raised.stream().map(Logger::getLevel).toList();
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        root.addAppender(log);
        try {
            raised.forEach(logger -> logger.setLevel(Level.TRACE));

            run(keep(), "keep", "operand-only-here", "--note=value-only-here");

            assertThat(log.list).extracting(ILoggingEvent::getFormattedMessage).noneMatch(message -> message.contains("only-here"));
        } finally {
            root.detachAppender(log);
            for (int index = 0; index < raised.size(); index++) {
                raised.get(index).setLevel(before.get(index));
            }
        }
    }
}
