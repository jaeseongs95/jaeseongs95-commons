// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.io.Serial;

/**
 * A tool that controls services ran and did not succeed. The message names the step and how it ended; what the tool wrote is not part of it, so that the caller decides what
 * of it is shown.
 */
public final class ServiceCommandException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The step, such as {@code sc.exe query name}. */
    private final String step;
    /** The exit status of the tool. */
    private final int exitCode;
    /** The standard output of the tool. */
    private final String stdout;
    /** The error output of the tool. */
    private final String stderr;
    /** Whether the tool did not end in time. */
    private final boolean timedOut;

    ServiceCommandException(String step, ToolAnswer answer) {
        super(step + (answer.timedOut() ? " timed out" : " failed (exit " + answer.exitCode() + ")"));
        this.step = step;
        this.exitCode = answer.exitCode();
        this.stdout = answer.stdout();
        this.stderr = answer.stderr();
        this.timedOut = answer.timedOut();
    }

    /**
     * The step that failed.
     *
     * @return the tool and what it was asked to do
     */
    public String step() {
        return step;
    }

    /**
     * How the tool ended.
     *
     * @return its answer
     */
    public ToolAnswer answer() {
        return new ToolAnswer(exitCode, stdout, stderr, timedOut);
    }
}
