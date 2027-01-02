// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The prepared answer of a secret input. */
@VeridgerKind("UNIT")
class ScriptedSecretInputTest {

    // TODO-CASE the scripted input gives the prepared array itself and counts the questions with the last prompt
    @Test
    void theAnswerIsGivenAndTheQuestionsAreCounted() {
        char[] answer = {'a'};
        ScriptedSecretInput input = new ScriptedSecretInput(answer);
        assertThat(input.reads()).isZero();
        assertThat(input.lastPrompt()).isNull();

        assertThat(input.read("first")).isSameAs(answer);
        assertThat(input.read("second")).isSameAs(answer);

        assertThat(input.reads()).isEqualTo(2);
        assertThat(input.lastPrompt()).isEqualTo("second");
        assertThat(new ScriptedSecretInput(null).read("p")).isNull();
    }
}
