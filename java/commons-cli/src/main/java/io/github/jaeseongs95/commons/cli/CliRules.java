// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.Objects;

/**
 * What a program that runs a command without an application context brings of its own; in a context these are beans.
 *
 * @param secrets what its command lines must not carry
 * @param deprecations what it has deprecated
 * @param phrases the words it puts into arguments
 */
public record CliRules(CommandLineSecrets secrets, CliDeprecations<?> deprecations, ArgumentPhrases phrases) {

    /**
     * Refuses a missing part.
     *
     * @throws NullPointerException when a component is {@code null}
     */
    public CliRules {
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(deprecations, "deprecations");
        Objects.requireNonNull(phrases, "phrases");
    }
}
