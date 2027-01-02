// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.PrintStream;

import io.github.jaeseongs95.commons.base.Utf8Boundary;

/**
 * The output of the process: the standard streams in the encoding of the console, UTF-8 where there is none ({@link Utf8Boundary#on}). It is the answer of the program and no log:
 * it is there before the logging of the application starts and after it ended, and no setting of the logging takes it away from the script that reads it.
 */
public final class StreamCliOutput implements CliOutput {

    private final PrintStream info;
    private final PrintStream warning;

    /** The output on the standard streams of this process. */
    public StreamCliOutput() {
        this.info = Utf8Boundary.on(System.out, System.console());
        this.warning = Utf8Boundary.on(System.err, System.console());
    }

    @Override
    public void info(String text) {
        info.println(text);
    }

    @Override
    public void warn(String text) {
        warning.println(text);
    }

    /**
     * The answer to a request for help or for the version ({@link CliHelp}), which comes before the application starts.
     *
     * @param text the answer
     */
    public static void help(String text) {
        Utf8Boundary.on(System.out, System.console()).println(text);
    }
}
