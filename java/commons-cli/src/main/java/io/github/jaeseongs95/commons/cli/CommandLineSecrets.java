// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * What a command line of a program must not carry: a secret given as an option, or a value that holds one whatever the option is called. The runner asks before any command runs,
 * once for each value an option is given with.
 */
@FunctionalInterface
public interface CommandLineSecrets {

    /**
     * Whether an option with this value is refused.
     *
     * @param option the name of the option without the dashes
     * @param value its value, or {@code null} when the option is given without one; it is only looked at, never kept or reported
     * @return what the refusal names, never a part of the value; empty when the option may stand on the line
     */
    Optional<String> refused(String option, @Nullable String value);

    /**
     * For a program that has no secrets.
     *
     * @return secrets that refuse nothing
     */
    static CommandLineSecrets none() {
        return (_, _) -> Optional.empty();
    }
}
