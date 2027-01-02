// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.Deprecations;

/**
 * The deprecated commands and options of a program. A command is looked up by its name, an option by {@code <command> --<option>}.
 *
 * @param <K> the type of the kinds
 * @param list every deprecation of the program
 * @param commandKind the kind of a command in the list
 * @param optionKind the kind of an option in the list
 */
public record CliDeprecations<K>(Deprecations<K> list, K commandKind, K optionKind) {

    /**
     * Refuses a missing part.
     *
     * @throws NullPointerException when a component is {@code null}
     */
    public CliDeprecations {
        Objects.requireNonNull(list, "list");
        Objects.requireNonNull(commandKind, "commandKind");
        Objects.requireNonNull(optionKind, "optionKind");
    }

    /**
     * For a program that has deprecated nothing.
     *
     * @return an empty list
     */
    public static CliDeprecations<String> none() {
        return new CliDeprecations<>(new Deprecations<>(List.of()), "command", "option");
    }
}
