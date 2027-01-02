// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.util.Objects;

/**
 * How a tool that controls services answered.
 *
 * @param exitCode its exit status; {@code -1} for a tool that did not end in time
 * @param stdout what it wrote to its standard output
 * @param stderr what it wrote to its error output
 * @param timedOut whether it was still running at its time limit and was ended
 */
public record ToolAnswer(int exitCode, String stdout, String stderr, boolean timedOut) {

    /**
     * Checks that the outputs are there.
     *
     * @throws NullPointerException when an output is {@code null}
     */
    public ToolAnswer {
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
    }

    /**
     * Whether the tool ended in time with exit status 0.
     *
     * @return {@code true} if it did
     */
    public boolean succeeded() {
        return !timedOut && exitCode == 0;
    }
}
