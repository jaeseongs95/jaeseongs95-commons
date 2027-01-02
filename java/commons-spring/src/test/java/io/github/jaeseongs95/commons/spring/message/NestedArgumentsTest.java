// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.context.support.StaticMessageSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.PhraseCatalog;

/** The arguments of a message that are phrases themselves. */
@VeridgerKind("UNIT")
class NestedArgumentsTest {

    private static final PhraseCatalog PHRASES = new PhraseCatalog(List.of(
            new PhraseCatalog.Phrase("phrase.oneOf", "one of {0}", Set.of("scope")),
            new PhraseCatalog.Phrase("phrase.number", "a number", Set.of("scope"))), null);

    // TODO-CASE an argument that is a phrase is translated with the sentence, its own values read the same way, and any other argument stays its text
    @Test
    void aPhraseIsTranslatedAndItsValuesToo() {
        Object[] arguments = new NestedArguments(PHRASES::match).of("scope", List.of("one of a number", "plain"));

        assertThat(arguments).hasSize(2);
        assertThat(arguments[1]).isEqualTo("plain");
        DefaultMessageSourceResolvable outer = (DefaultMessageSourceResolvable) arguments[0];
        assertThat(outer.getCodes()).containsExactly("phrase.oneOf");
        assertThat(outer.getDefaultMessage()).isEqualTo("one of a number");

        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("phrase.oneOf", Locale.KOREAN, "{0} 가운데 하나");
        messages.addMessage("phrase.number", Locale.KOREAN, "숫자");
        messages.addMessage("sentence", Locale.KOREAN, "{0} / {1}");
        assertThat(messages.getMessage("sentence", arguments, Locale.KOREAN)).isEqualTo("숫자 가운데 하나 / plain");
    }
}
