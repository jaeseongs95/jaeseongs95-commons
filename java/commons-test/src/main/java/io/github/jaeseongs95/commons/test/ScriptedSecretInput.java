// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SecretInput;

/** A {@link SecretInput} that gives a prepared answer and tells how it was asked. It gives the array itself, so a test can see that the caller cleared it. */
public final class ScriptedSecretInput implements SecretInput {

    private final char @Nullable [] answer;
    private int reads;
    private @Nullable String lastPrompt;

    /**
     * An input with this answer to every question.
     *
     * @param answer the characters, or {@code null} for the end of the input
     */
    public ScriptedSecretInput(char @Nullable [] answer) {
        this.answer = answer;
    }

    @Override
    public synchronized char @Nullable [] read(String prompt) {
        reads++;
        lastPrompt = prompt;
        return answer;
    }

    /**
     * How often a secret was asked for.
     *
     * @return the number of calls of {@link #read}
     */
    public synchronized int reads() {
        return reads;
    }

    /**
     * The prompt of the last question.
     *
     * @return the prompt, or {@code null} when nothing was asked
     */
    public synchronized @Nullable String lastPrompt() {
        return lastPrompt;
    }
}
