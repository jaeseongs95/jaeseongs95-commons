// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.context.NoSuchMessageException;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CliMessagesTest {

    // TODO-CASE A bundle of the program goes before the one of the module, which has every reason of the frame in both languages.
    @Test
    void theProgramGoesBeforeTheModule() {
        CliMessages english = TestPrograms.messages().in(Locale.ENGLISH);
        CliMessages korean = TestPrograms.messages().in(Locale.KOREAN);

        assertThat(english.get(CliError.UNKNOWN_COMMAND.messageKey())).isEqualTo("This program has no such command.");
        assertThat(english.get(CliError.MISSING_COMMAND.messageKey())).isEqualTo("No command was given.");
        for (CliError reason : CliError.values()) {
            for (CliMessages messages : List.of(english, korean, CliMessages.of(List.of(), ArgumentPhrases.none()).in(Locale.ENGLISH))) {
                assertThat(messages.get(reason.messageKey(), "a", "b")).as(reason.name()).isNotBlank();
            }
        }
        assertThat(korean.get(CliError.MISSING_ARGUMENT.messageKey())).isNotEqualTo(english.get(CliError.MISSING_ARGUMENT.messageKey()));
    }

    // TODO-CASE A key that neither has is an error.
    @Test
    void anUnknownKeyIsAnError() {
        assertThatThrownBy(() -> TestPrograms.messages().in(Locale.ENGLISH).get("no.such.key")).isInstanceOf(NoSuchMessageException.class);
    }
}
