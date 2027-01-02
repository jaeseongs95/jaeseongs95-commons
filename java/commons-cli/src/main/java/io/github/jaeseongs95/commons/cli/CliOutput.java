// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

/** Where what a successful command says goes; refusals are not printed here, Boot reports them ({@link CliFailureAnalyzer}). */
public interface CliOutput {

    /**
     * What the command says.
     *
     * @param text the text, without a line end
     */
    void info(String text);

    /**
     * A notice about something the command did not do but went on without (it is no refusal). It goes to the standard error, so that what a successful command prints stays what a
     * script reads.
     *
     * @param text the text, without a line end
     */
    void warn(String text);
}
