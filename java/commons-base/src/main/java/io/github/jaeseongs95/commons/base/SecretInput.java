// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import org.jspecify.annotations.Nullable;

/** Where a secret comes into a program: never from an argument or the environment, where other programs and histories can read it. */
@FunctionalInterface
public interface SecretInput {

    /**
     * Reads one secret.
     *
     * @param prompt what a person at a terminal is asked; an input that no person types shows nothing
     * @return the characters, which the caller clears, or {@code null} at the end of the input
     * @throws SecretInputException when no secret can be read
     */
    char @Nullable [] read(String prompt);
}
