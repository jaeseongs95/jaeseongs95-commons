// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.Console;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * A secret a person types at the terminal without echo ({@link Console#readPassword}). Since Java 22 {@code System.console()} is also non-null when the standard streams are
 * redirected, so that the terminal is asked for ({@link Console#isTerminal()}).
 */
public final class ConsoleSecretInput implements SecretInput {

    /** An input on the console of the process. */
    public ConsoleSecretInput() {
    }

    @Override
    public char @Nullable [] read(String prompt) {
        Objects.requireNonNull(prompt, "prompt");
        Console console = System.console();
        if (console == null || !console.isTerminal()) {
            throw new SecretInputException(SecretInputException.Reason.NO_TERMINAL);
        }
        return console.readPassword("%s ", prompt);
    }
}
